(ns mono.agent.tools.grep
  (:require [clojure.string :as str]
            [mono.agent.tools.bash :as bash]))

(defn- build-rg-command [{:keys [pattern path glob case-insensitive context]}]
  (let [args (cond-> ["rg" "--column" "--line-number" "--no-heading" "--color" "never"]
               case-insensitive (conj "-i")
               context (conj (str "-C " context))
               glob (conj (str "-g '" glob "'"))
               true (conj (str "'" pattern "'"))
               path (conj path))]
    (str/join " " args)))

(defn execute
  [tool-id args]
  (let [command (build-rg-command args)
        result (bash/execute tool-id {:command command})]
    ;; We wrap bash/execute result but can post-process if needed
    ;; to match the specific output format.
    result))

(def tool-definition
  {:name "grep"
   :label "grep"
   :description "Search for patterns in file contents using ripgrep. Supports regex, globs, and context lines."
   :execute execute
   :input-schema {:type "object"
                  :properties {:pattern {:type "string" :description "Search regex"}
                               :path {:type "string" :description "Path to search"}
                               :glob {:type "string" :description "Glob filter"}
                               :case-insensitive {:type "boolean" :description "Case insensitive search"}
                               :context {:type "number" :description "Context lines"}}
                  :required ["pattern"]}})
