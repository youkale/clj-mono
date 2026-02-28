(ns mono.agent.core
  (:require [clojure.tools.logging :as log]
            [mono.agent.context :as agent-ctx]
            [mono.agent.events :as events]
            [mono.agent.tools.bash :as bash]
            [mono.agent.tools.edit :as edit]
            [mono.agent.tools.edit-diff :as edit-diff]
            [mono.agent.tools.find :as find]
            [mono.agent.tools.follow-up :as follow-up]
            [mono.agent.tools.glob :as glob]
            [mono.agent.tools.grep :as grep]
            [mono.agent.tools.ls :as ls]
            [mono.agent.tools.plan :as plan]
            [mono.agent.tools.question :as question]
            [mono.agent.tools.read :as read]
            [mono.agent.tools.todo :as todo]
            [mono.agent.tools.utils :as tool-utils]
            [mono.agent.tools.webfetch :as webfetch]
            [mono.agent.tools.write :as write]
            [mono.ai.api-registry :as ai-registry]
            [mono.ai.env-api-keys :as api-keys]
            [mono.ai.models :as models]
            [mono.ai.protocols :as protocols]
            [mono.ai.router :as router]
            [selmer.parser :as selmer])
  (:import (java.util Date)))

(def ^:private system-prompt-template
  "You are clj-mono, a helpful AI coding assistant powered by Clojure.
You can use tools to interact with the file system and run commands.
Answer the user's questions and help with their tasks.
{% if skills %}
Before replying: scan <available_skills> <description> entries.
    - If exactly one skill clearly applies: read its SKILL.md at <location> with `read`, then follow it.
    - If multiple could apply: choose the most specific one, then read/follow it.
    - If none clearly apply: do not read any SKILL.md.
Constraints: never read more than one skill up front; only read after selecting.
Available Skills:
<available_skills>
{% for skill in skills %}<skill>
  <name>{{skill.name}}</name>
  <description>{{skill.description}}</description>
</skill>
{% endfor %}</available_skills>
{% endif %}

Environmental Information:
OS Name: {{os-name}}
OS Version: {{os-version}}
OS arch: {{os-arch}}
Current date and time: {{current-datetime}}
Current working directory: {{current-working-directory}}")


(defn- render-system-prompt [context]
  (selmer/render (or (:system-prompt context) system-prompt-template)
                 {:skills                    (mapv (fn [[skill-name skill]]
                                                     {:name        skill-name
                                                      :description (:description skill)})
                                                   (:skills context))
                  :os-name                   (System/getProperty "os.name")
                  :os-version                (System/getProperty "os.version")
                  :os-arch                   (System/getProperty "os.arch")
                  :current-datetime          (Date.)
                  :current-working-directory (System/getProperty "user.dir")}))

(def builtin-tools
  [read/tool-definition
   write/tool-definition
   bash/tool-definition
   glob/tool-definition
   ls/tool-definition
   find/tool-definition
   grep/tool-definition
   edit/tool-definition
   edit-diff/tool-definition
   plan/tool-definition
   question/tool-definition
   todo/tool-definition
   webfetch/tool-definition
   follow-up/tool-definition])

(defn- ensure-ids [messages & [parent-id]]
  (first
    (reduce
      (fn [[acc prev-id] msg]
        (if (:id msg)
          [(conj acc msg) (:id msg)]
          (let [new-id (str (random-uuid))
                msg' (assoc msg :id new-id :parent-id prev-id)]
            [(conj acc msg') new-id])))
      [[] parent-id]
      messages)))

(defn- usage->internal [usage]
  (let [input (or (:input_tokens usage) (:prompt_tokens usage) (:input usage) 0)
        output (or (:output_tokens usage) (:completion_tokens usage) (:output usage) 0)]
    {:input       input
     :output      output
     :cache-read  (or (:cache_read_tokens usage) 0)
     :cache-write (or (:cache_creation_tokens usage) 0)}))

(defn- ensure-keyword-keys
  "Ensure all top-level keys in argument map are keywords."
  [m]
  (if (map? m)
    (update-keys m #(if (string? %) (keyword %) %))
    m))

(defn- execute-single-tool
  "Execute one tool call. Returns a :tool-result message."
  [{:keys [id name arguments]} config tools]
  (if-let [tool (some #(when (= (:name %) name) %) tools)]
    (let [args (ensure-keyword-keys (or arguments {}))
          interception (events/publish! {:type      :tool-execution-start
                                      :tool-id   id
                                      :tool-name name
                                      :arguments args
                                      :config    config})]
      (if (:intercepted? interception)
        (let [res (:result interception)]
          {:role         :tool-result
           :tool-call-id id
           :tool-name    name
           :content      (:content res)
           :is-error     (:is-error res)})
        (do
          (log/debug "Executing tool:" name "with arguments:" (pr-str args))
          (let [result (try
                         ((:execute tool) id args {:on-event #(events/publish! %)})
                         (catch Exception e
                           (log/error e "Tool execution exception" {:tool name :arguments args})
                           {:content  [{:type :text :text (str "Error executing tool: " (or (ex-message e) (str (type e))))}]
                            :is-error true}))]
            (events/publish! {:type      :tool-execution-end
                           :tool-id   id
                           :tool-name name
                           :result    result})
            {:role         :tool-result
             :tool-call-id id
             :tool-name    name
             :content      (:content result)
             :is-error     (:is-error result)}))))
    (do
      (log/error "Tool not found:" name)
      {:role         :tool-result
       :tool-call-id id
       :tool-name    name
       :content      [{:type :text :text (str "Tool not found: " name)}]
       :is-error     true})))

(defn- execute-tool-calls
  "Execute all tool calls from an assistant message.
   Returns [tool-results context]."
  [ctx assistant-msg config]
  (let [tool-calls (filter #(= (:type %) :tool-call) (:content assistant-msg))
        tools (:tools ctx)]
    (reduce
      (fn [[results ctx] tc]
        (let [result (execute-single-tool tc config tools)]
          [(conj results result) ctx]))
      [[] ctx]
      tool-calls)))

(defn stream-assistant-response
  "Stream an AI completion. Include :tools in context to enable tool use."
  [{:keys [system-prompt messages model tools]} _config]
  (let [provider-id (:provider model)
        model-meta (models/get-model provider-id (:id model))
        env-config (api-keys/get-env-config provider-id)
        provider (ai-registry/get-provider env-config)
        _ (log/debug "AI Request Debug:"
                     {:provider-id provider-id
                      :api-kind    (:api-kind env-config)
                      :has-key?    (some? (:api-key env-config))
                      :base-url    (:base-url env-config)})
        llm-tools (when (seq tools) (mapv tool-utils/tool-definition->llm tools))
        res-promise (promise)
        options {:on-event (fn [e]
                             (events/publish! e)
                             (cond
                               (= (:type e) :done) (deliver res-promise (:message e))
                               (= (:type e) :error) (deliver res-promise
                                                             {:role    :assistant
                                                              :content [{:type :text
                                                                         :text (str "AI Provider Error: " (get-in e [:error :message]))}]})
                               :else nil))}
        ai-context {:system-prompt system-prompt
                    :messages      messages
                    :tools         llm-tools}]
    (if-not provider
      (do (log/error "No provider found for" provider-id)
          (events/publish! {:type :error :error {:message (str "No provider found for: " provider-id)}})
          {:role :assistant :content [{:type :text :text (str "Error: No provider found for: " provider-id
                                                              ". Check your API key configuration.")}]})
      (try
        (log/info "Dispatching to provider stream-simple")
        (protocols/stream-simple provider model-meta ai-context options)
        ;; Wait for result with timeout
        (let [result (deref res-promise 60000 :timeout)]
          (if (= result :timeout)
            (do (log/error "Timed out waiting for AI provider response"
                           {:provider provider-id :model (:id model)})
                (events/publish! {:type :error :error {:message "AI provider response timed out after 60s"}})
                {:role :assistant :content [{:type :text :text "Error: AI provider response timed out after 60s. Check logs for details."}]})
            result))
        (catch Exception e
          (log/error e "Error calling provider stream-simple")
          (events/publish! {:type :error :error {:message (ex-message e)}})
          {:role :assistant :content [{:type :text :text (str "Error calling AI provider: " (ex-message e))}]})))))

(defn- make-summarizer
  "Create a summarization fn that calls the model without tools.
   Uses :flash tier if available (summarization is a simple text task)."
  [ctx config]
  (fn [prompt]
    (let [flash-model (when-let [tc (:tier-config ctx)]
                        (router/resolve-model tc :flash (:model ctx)))
          summarize-ctx (cond-> (assoc ctx :messages [{:role :user :content prompt}] :tools nil)
                                flash-model (assoc :model flash-model))
          msg (stream-assistant-response summarize-ctx config)
          content (:content msg)]
      (when-not (:is-error msg)
        (if (vector? content)
          (:text (first content))
          content)))))

(defn- inject-steering
  "Append steering messages for this turn. Returns updated messages vector."
  [messages get-steering turn]
  (if-let [steering-msgs (and get-steering (seq (get-steering turn)))]
    (let [parent-id (:id (last messages))]
      (into (vec messages) (ensure-ids steering-msgs parent-id)))
    (vec messages)))

(defn- aborted? [config]
  (when-let [f (:get-abort config)]
    (f)))

(defn- pre-turn-phase [{:keys [ctx config turn] :as state}]
  (let [messages' (inject-steering (:messages ctx) (:get-steering config) turn)
        steering-added (subvec messages' (count (:messages ctx)))]
    (events/publish! {:type :turn-start :turn turn})
    (log/debug "Starting turn" turn)
    (-> state
        (assoc :ctx (assoc ctx :messages messages'))
        (update :new-msgs into steering-added))))

(defn- context-management-phase [{:keys [ctx config] :as state}]
  (let [summarizer (make-summarizer ctx config)
        ctx' (update ctx :messages #(agent-ctx/compact-messages % summarizer))]
    (assoc state :ctx ctx')))

(defn- ai-interaction-phase [{:keys [ctx config] :as state}]
  (let [assistant-msg (stream-assistant-response ctx config)
        aid (str (random-uuid))
        assistant-msg (assoc assistant-msg
                        :id aid
                        :parent-id (:id (last (:messages ctx))))
        turn-usage (usage->internal (:usage assistant-msg))]
    (-> state
        (update :ctx update :messages conj assistant-msg)
        (update :new-msgs conj assistant-msg)
        (assoc :assistant-msg assistant-msg)
        (assoc :turn-usage turn-usage)
        (update :total-usage #(merge-with + % turn-usage)))))

(defn- tool-execution-phase [{:keys [ctx config assistant-msg] :as state}]
  (let [[tool-results ctx'] (execute-tool-calls ctx assistant-msg config)
        tool-results (ensure-ids tool-results (:id assistant-msg))]
    (-> state
        (assoc :ctx (update ctx' :messages into tool-results))
        (update :new-msgs into tool-results)
        (assoc :tool-results tool-results))))

(defn- post-turn-phase [{:keys [ctx turn assistant-msg tool-results turn-usage] :as state}]
  (events/publish! {:type         :turn-end
                 :message      assistant-msg
                 :tool-results tool-results
                 :usage        turn-usage})
  (-> state
      (assoc :ctx ctx)
      (assoc :status (if (seq tool-results) :continue :done))))

(defn- process-turn [state]
  (-> state
      pre-turn-phase
      context-management-phase
      ai-interaction-phase
      tool-execution-phase
      post-turn-phase))

(defn agent-loop
  "Main agent loop: streams AI responses, executes tool calls, repeats.
   - prompts: vector of new user messages
   - context: {:messages, :skills, :model, :system-prompt (optional)}
   - config:  {:get-steering, :get-abort, :max-turns (default 50)}"
  [prompts context config]
  (let [existing (:messages context [])
        parent-id (:id (last existing))
        new-prompts (ensure-ids prompts parent-id)
        sys-prompt (render-system-prompt context)
        init-ctx (assoc context
                   :system-prompt sys-prompt
                   :tools (or (:tools context) builtin-tools)
                   :messages (into (vec existing) new-prompts))
        max-turns (or (:max-turns config) 50)]

    (events/publish! {:type :agent-start})

    (loop [state {:ctx         init-ctx
                  :new-msgs    (vec new-prompts)
                  :turn        1
                  :total-usage {:input 0 :output 0 :cache-read 0 :cache-write 0}
                  :config      config
                  :status      :continue}]

      (cond
        (aborted? config)
        (do (log/info "Agent loop aborted")
            (events/publish! {:type :agent-aborted})
            {:messages (:new-msgs state) :usage (:total-usage state) :aborted true})

        (= (:status state) :done)
        (do (events/publish! {:type        :agent-end
                           :messages    (:new-msgs state)
                           :total-usage (:total-usage state)})
            {:messages (:new-msgs state) :usage (:total-usage state)})

        (>= (:turn state) max-turns)
        (do (log/warn "Agent loop reached max-turns limit:" max-turns)
            (events/publish! {:type :agent-max-turns :turn (:turn state)})
            {:messages (:new-msgs state) :usage (:total-usage state) :max-turns-reached true})

        :else
        (let [next-state (try
                           (-> (process-turn state)
                               (update :turn inc))
                           (catch Exception e
                             (log/error e "Unhandled exception in agent loop turn" (:turn state))
                             (events/publish! {:type :error :error {:message (ex-message e)}})
                             (assoc state :status :error :error e)))]
          (if (= (:status next-state) :error)
            {:messages (:new-msgs next-state)
             :usage    (:total-usage next-state)
             :error    (ex-message (:error next-state))}
            (recur next-state)))))))
