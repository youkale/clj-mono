(ns mono.coding-agent.cli
  (:require [clojure.tools.cli :refer [parse-opts]]
            [clojure.string :as str]))

(def cli-options
  [["-m" "--model MODEL" "Model ID to use"
    :default "anthropic/claude-3-5-sonnet-20240620"]
   ["-p" "--provider PROVIDER" "Provider to use"
    :default "anthropic"]
   ["-v" "--version" "Print version and exit"]
   ["-h" "--help" "Show help"]])

(defn usage [options-summary]
  (->> ["Clojure Coding Agent"
        ""
        "Usage: clj-mono [options] [prompt]"
        ""
        "Options:"
        options-summary
        ""]
       (str/join "\n")))

(defn parse-args [args]
  (let [{:keys [options arguments errors summary]} (parse-opts args cli-options)]
    (cond
      (:help options) {:exit-message (usage summary) :ok? true}
      (:version options) {:exit-message "clj-mono 0.1.0" :ok? true}
      errors {:exit-message (str/join "\n" errors)}
      :else {:options options :arguments arguments})))
