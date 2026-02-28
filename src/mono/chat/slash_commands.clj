(ns mono.chat.slash-commands
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [mono.agent.context :as agent-ctx]
            [mono.agent.tasks :as tasks]
            [mono.ai.router :as router]
            [mono.tui.color :as color]))

(def ^:private max-inline-file-chars 20000)

(defn- inline-file-reference [raw-path]
  (let [cwd  (System/getProperty "user.dir")
        file (if (.isAbsolute (io/file raw-path))
               (io/file raw-path)
               (io/file cwd raw-path))]
    (cond
      (not (.exists file))
      (do
        (println (str (color/get-ansi :yellow) "[warn] file not found: " raw-path color/RESET))
        (str "@" raw-path))

      (not (.isFile file))
      (do
        (println (str (color/get-ansi :yellow) "[warn] not a file: " raw-path color/RESET))
        (str "@" raw-path))

      :else
      (try
        (let [content (slurp file)
              trimmed (if (> (count content) max-inline-file-chars)
                        (str (subs content 0 max-inline-file-chars)
                             "\n\n...[truncated]")
                        content)]
          (str "<file path=\"" (.getPath file) "\">\n"
               trimmed
               "\n</file>"))
        (catch Exception e
          (log/warn e "Failed to inline file reference" raw-path)
          (str "@" raw-path))))))

(defn- expand-file-references [input]
  (str/replace input #"(^|\s)@([^\s]+)"
               (fn [[_ prefix raw-path]]
                 (str prefix (inline-file-reference raw-path)))))

(defn- format-skill-xml [skill args]
  (str "<skill name=\"" (:name skill) "\">\n"
       (when (not (str/blank? args))
         (str "<args>\n" args "\n</args>\n"))
       "\n"
       (:content skill)
       "\n</skill>"))

(defn- handle-skill-command [skills-map input]
  (let [match (re-find #"^/skill:([a-z0-9-]+)(?:\s+(.*))?$" input)]
    (if match
      (let [[_ name args] match
            skill (get skills-map name)]
        (if skill
          (do
            (log/info "Expanding skill: " name)
            (format-skill-xml skill (or args "")))
          (do
            (log/warn "Skill not found: " name)
            input)))
      input)))

(defn- handle-history-command [history active-node-id]
  (println (str (color/get-ansi :bold) "\n--- Conversation Tree ---" color/RESET))
  (let [leaves (agent-ctx/get-leaves history)]
    (doseq [[idx leaf] (map-indexed vector (sort-by :timestamp leaves))]
      (let [is-active (= (:id leaf) active-node-id)
            branch (agent-ctx/get-branch history (:id leaf))
            is-on-active-branch (some #(= (:id %) active-node-id) branch)
            first-user-msg (some #(when (= (:role %) :user) %) branch)
            preview (if first-user-msg
                      (let [text (str (:content first-user-msg))]
                        (if (> (count text) 40) (str (subs text 0 37) "...") text))
                      "No preview")]
        (printf "  %s[%d] ID: %s... (Messages: %d) Preview: %s%s\n"
                (if is-on-active-branch "*" " ")
                (inc idx) (subs (:id leaf) 0 8) (count branch) preview
                (if is-active (str (color/get-ansi :yellow) " (ACTIVE)" color/RESET) "")))))
  (println))

(defmulti handle-command (fn [_session input]
                           (let [cmd (first (str/split (str/trim input) #"\s+"))]
                             (if (str/starts-with? cmd "/")
                               (keyword (subs cmd 1))
                               :default))))

(defmethod handle-command :default [_session input]
  {:input input})

(defmethod handle-command :settings [_session input]
  (let [parts (str/split (str/trim input) #"\s+")
        [_ k v] parts]
    (if (and k v)
      {:input nil :action :settings :key (keyword k) :value v}
      (do
        (println (str "\n" (color/get-ansi :bold) "--- Mono Settings ---" color/RESET))
        {:input nil :action :settings}))))

(defmethod handle-command :model [session input]
  (let [parts (str/split (str/trim input) #"\s+")
        model-id (second parts)]
    (if (str/blank? model-id)
      (do
        (println (str "Current model: " (color/get-ansi :br-blue) (:model-id session) color/RESET))
        (println "Usage: /model <provider>/<model-name>")
        {:input nil})
      (let [[provider-id] (str/split model-id #"/")]
        (if (contains? #{"anthropic" "openai" "google" "openrouter"} provider-id)
          {:input nil :action :model :model-id model-id :provider-id provider-id}
          (do (println (str (color/get-ansi :red) "Unknown provider: " provider-id color/RESET))
              (println "Valid providers: anthropic, openai, google, openrouter")
              {:input nil}))))))

(defmethod handle-command :history [session _input]
  (handle-history-command (:messages session) (:active-node-id session))
  {:input nil :action :history})

(defmethod handle-command :status [session _input]
  (let [model-id (:model-id session)
        provider (:provider-id session)
        cwd (System/getProperty "user.dir")
        active-tasks (filter #(#{"pending" "in_progress"} (:status %)) (tasks/get-tasks))
        tier-config (:tier-config session)
        tier-override (:tier-override session)]
    (println (str "\n" (color/get-ansi :bold) "--- Mono Status ---" color/RESET))
    (printf "  %-10s : %s\n" "Model" model-id)
    (printf "  %-10s : %s\n" "Provider" provider)
    (printf "  %-10s : %s\n" "Directory" cwd)
    (printf "  %-10s : %d\n" "Tasks" (count active-tasks))
    (printf "  %-10s : %s\n" "Tier"
            (if tier-override
              (str (router/tier-label tier-override) " (locked)")
              "auto"))
    (when tier-config
      (doseq [tier [:flash :default :thinking]]
        (when-let [cfg (get tier-config tier)]
          (printf "  %-10s : %s/%s\n" (str "  " (router/tier-label tier)) (:provider cfg) (:id cfg)))))
    (println)
    {:input nil}))

(defmethod handle-command :tier [session input]
  (let [parts (str/split (str/trim input) #"\s+")
        arg   (second parts)
        tier-config (:tier-config session)]
    (cond
      ;; /tier — display current config
      (str/blank? arg)
      (do
        (println (str "\n" (color/get-ansi :bold) "--- Model Tiers ---" color/RESET))
        (let [override (:tier-override session)]
          (printf "  %-10s : %s\n" "Mode"
                  (if override
                    (str (router/tier-label override) " (locked)")
                    "auto")))
        (doseq [tier [:flash :default :thinking]]
          (let [cfg (get tier-config tier)]
            (printf "  %-10s : %s\n"
                    (router/tier-label tier)
                    (if cfg
                      (str (:provider cfg) "/" (:id cfg))
                      (color/colorize :grey "not configured")))))
        (println "\nUsage: /tier flash|default|thinking|auto")
        {:input nil})

      ;; /tier auto — restore auto selection
      (= arg "auto")
      {:input nil :action :tier :tier-override nil}

      ;; /tier flash|default|thinking — lock to specific tier
      (contains? #{"flash" "default" "thinking"} arg)
      {:input nil :action :tier :tier-override (keyword arg)}

      :else
      (do (println (str (color/get-ansi :red) "Invalid tier: " arg color/RESET))
          (println "Valid tiers: flash, default, thinking, auto")
          {:input nil}))))

(defmethod handle-command :clear [_session _input]
  (println (str (color/get-ansi :green) "Context cleared." color/RESET))
  {:input nil :action :clear})

(defmethod handle-command :plan [_session input]
  (let [query (str/trim (if (> (count input) 5) (subs input 5) ""))]
    (if (str/blank? query)
      (do (println "Usage: /plan <what you want to do>") {:input nil})
      {:input (str "Please create a detailed plan using the 'plan' tool for: " query)})))

(defmethod handle-command :checkout [session input]
  (let [parts (str/split input #"\s+")
        id-prefix (second parts)]
    (if (str/blank? id-prefix)
      (do (println "Usage: /checkout <id-prefix>") {:input nil})
      (let [history (:messages session)
            match (some #(when (str/starts-with? (:id %) id-prefix) %) history)]
        (if match
          (do
            (println "Switched to branch ending at" (:id match))
            {:input nil :action :checkout :target-id (:id match)})
          (do
            (println "No message found with ID prefix:" id-prefix)
            {:input nil}))))))

(defn- handle-built-in-commands [session input]
  (handle-command session input))

(defn process-user-input [session input]
  (let [skills-map (:skills session)
        result     (cond
                     (str/starts-with? input "!")
                     {:input (subs input 1) :action :shell}

                     (str/starts-with? input "/")
                     (let [processed (handle-skill-command skills-map input)]
                       (if (= processed input)
                         (handle-built-in-commands session input)
                         {:input processed}))

                     :else
                     {:input input})]
    (if (and (string? (:input result))
             (not= :shell (:action result)))
      (update result :input expand-file-references)
      result)))
