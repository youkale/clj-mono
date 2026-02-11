(ns mono.agent.tools.glob
  (:require [babashka.fs :as fs]
            [clojure.string :as str]))

(defn execute
  "执行 glob 模式匹配，在指定目录下查找文件。"
  [_ {:keys [pattern path]} & _]
  (try
    (let [root    (or path (System/getProperty "user.dir"))
          results (->> (fs/glob root pattern)
                       (map #(str (fs/absolutize %)))
                       (vec))]
      {:content  [{:type :text :text (str/join "\n" results)}]
       :details  {:count (count results)}
       :is-error false})
    (catch Exception e
      {:content  [{:type :text :text (str "Glob error: " (.getMessage e))}]
       :is-error true})))

(def tool-definition
  {:name         "glob"
   :label        "glob"
   :description  "Find files using glob patterns (e.g. src/**/*.clj). Optional path defaults to current directory."
   :execute      execute
   :input-schema {:type       "object"
                  :properties {:pattern {:type "string" :description "Glob pattern"}
                               :path    {:type "string" :description "Directory to search in"}}
                  :required   ["pattern"]}})
