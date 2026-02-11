(ns mono.coding-agent.cli
  (:require [babashka.cli :as cli]
            [clojure.string :as str]
            [mono.config :as config]))

(def cli-spec
  {:model    {:desc  "Model ID (e.g. anthropic/claude-3-5-sonnet-20240620)"
              :alias :m}
   :provider {:desc  "Provider ID (anthropic, openai, google, openrouter)"
              :alias :p}
   :tier     {:desc     "Model tier: flash, default, thinking"
              :alias    :t
              :validate {:pred   #(contains? #{"flash" "default" "thinking"} %)
                         :ex-msg "Must be flash, default, or thinking"}}
   :version  {:desc   "Print version and exit"
              :alias  :v
              :coerce :boolean}
   :help     {:desc   "Show help"
              :alias  :h
              :coerce :boolean}})

(defn usage []
  (->> ["Clojure Coding Agent"
        ""
        "Usage: clj-mono [options] [prompt]"
        ""
        "Options:"
        (cli/format-opts {:spec cli-spec})
        ""]
       (str/join "\n")))

(defn parse-args [args]
  (try
    (let [{:keys [opts args]} (cli/parse-args args {:spec cli-spec})]
      (cond
        (:help opts)    {:exit-message (usage) :ok? true}
        (:version opts) {:exit-message (str "clj-mono " config/version) :ok? true}
        :else           {:options opts :arguments args}))
    (catch Exception e
      {:exit-message (ex-message e)})))
