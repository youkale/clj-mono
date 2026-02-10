(ns mono.agent.core
  (:require [mono.agent.types :as types]
            [mono.agent.tools.read :as read]
            [mono.agent.tools.write :as write]
            [mono.agent.tools.bash :as bash]
            [mono.agent.tools.glob :as glob]
            [mono.agent.tools.grep :as grep]
            [mono.agent.tools.edit :as edit]
            [mono.agent.tools.utils :as tool-utils]
            [mono.agent.context :as agent-ctx]
            [mono.ai.models :as models]
            [mono.ai.api-registry :as ai-registry]
            [mono.ai.protocols :as protocols]
            [mono.ai.env-api-keys :as api-keys]
            [mono.logger :as log]
            [clojure.string :as str]))

(defn- render-skills-prompt [skills]
  (if (empty? skills)
    ""
    (let [skills-xml (str/join "\n"
                               (for [[name skill] skills]
                                 (str "<skill>\n"
                                      "  <name>" name "</name>\n"
                                      "  <description>" (:description skill) "</description>\n"
                                      "</skill>")))]
      (str "\n\nAvailable Skills:\n"
           "<available_skills>\n"
           skills-xml
           "\n</available_skills>\n"
           "Users can invoke skills using /skill:name [args]. If you think a skill would be useful, you can suggest the user to run it."))))

(def default-system-prompt
  "You are clj-mono, a helpful AI coding assistant powered by Clojure.
You can use tools to interact with the file system and run commands.
Answer the user's questions and help with their tasks.")

(def builtin-tools
  [read/tool-definition
   write/tool-definition
   bash/tool-definition
   glob/tool-definition
   grep/tool-definition
   edit/tool-definition])

(defn- push-event [on-event event]
  (when on-event
    (on-event event)))

(defn- execute-tool-calls [tools assistant-msg on-event]
  (let [content (:content assistant-msg)
        tool-calls (filter #(= (:type %) :toolCall) content)]
    (mapv
     (fn [{:keys [id name arguments]}]
       (let [tool (some #(when (= (:name %) name) %) builtin-tools)]
         (if tool
           (do
             (push-event on-event {:type :tool_execution_start :tool-id id :tool-name name :arguments arguments})
             (let [result (try
                            ((:execute tool) id arguments)
                            (catch Exception e
                              {:content [{:type :text :text (str "Error executing tool: " (.getMessage e))}]
                               :is-error true}))]
               (let [tool-result-msg {:role :toolResult
                                      :toolCallId id
                                      :toolName name
                                      :content (:content result)
                                      :isError (:is-error result)}]
                 (push-event on-event {:type :tool_execution_end :tool-id id :tool-name name :result result})
                 tool-result-msg)))
           (let [error-msg {:role :toolResult
                            :toolCallId id
                            :toolName name
                            :content [{:type :text :text (str "Tool not found: " name)}]
                            :isError true}]
             (log/error "Tool not found:" name)
             error-msg))))
     tool-calls)))

(defn stream-assistant-response
  [{:keys [system-prompt messages tools model] :as context}
   {:keys [on-event] :as config}
   & [no-tools?]]
  (let [provider-id (:provider model)
        api-key (api-keys/get-api-key provider-id)
        model-meta (models/get-model provider-id (:id model))
        provider (ai-registry/get-provider model-meta api-key)
        llm-tools (when-not no-tools? (mapv tool-utils/tool-definition->llm builtin-tools))
        result-atom (atom nil)
        options {:on-event (fn [e]
                            (push-event on-event e)
                            (when (= (:type e) :done)
                              (reset! result-atom (:message e))))}
        ai-context {:systemPrompt system-prompt
                    :messages messages
                    :tools llm-tools}]
    (if provider
      (do
        (protocols/stream-simple provider model-meta ai-context options)
        @result-atom)
      (do
        (log/error "No provider found for" provider-id)
        {:role :assistant :content [{:type :text :text "Error: No provider found"}]}))))

(defn- get-summarizer [context config]
  (fn [prompt]
    (let [msg (stream-assistant-response (assoc context :messages [{:role :user :content prompt}])
                                         config
                                         true)]
      (let [content (:content msg)]
        (if (vector? content)
          (:text (first content))
          content)))))

(defn agent-loop
  [prompts context config]
  (let [new-messages (atom prompts)
        skills (:skills context)
        system-prompt (str (or (:system-prompt context) default-system-prompt)
                           (render-skills-prompt skills))
        current-context (atom (assoc context
                                     :system-prompt system-prompt
                                     :messages (into [] (concat (:messages context) prompts))))
        on-event (:on-event config)]

    (push-event on-event {:type :agent_start})

    (loop [turn 1]
      (log/debug "Starting turn" turn)
      (push-event on-event {:type :turn_start :turn turn})

      ;; Apply context pruning
      (let [summarizer (get-summarizer @current-context config)]
        (swap! current-context update :messages #(agent-ctx/compact-messages % summarizer)))

      (let [assistant-msg (stream-assistant-response @current-context config)]
        (swap! new-messages conj assistant-msg)
        (swap! current-context update :messages conj assistant-msg)

        (let [tool-results (execute-tool-calls (:tools @current-context) assistant-msg on-event)]
          (push-event on-event {:type :turn_end :message assistant-msg :tool-results tool-results})

          (if (seq tool-results)
            (do
              (doseq [res tool-results]
                (swap! new-messages conj res)
                (swap! current-context update :messages conj res))
              (recur (inc turn)))
            (do
              (push-event on-event {:type :agent_end :messages @new-messages})
              @new-messages)))))))
