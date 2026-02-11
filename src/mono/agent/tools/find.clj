(ns mono.agent.tools.find
  (:require [babashka.fs :as fs]
            [clojure.string :as str]))

(defn execute
  "在指定目录下递归查找匹配文件名模式的文件，支持 * 通配符。结果最多返回 100 条。"
  [_ {:keys [path pattern]} & [options]]
  (let [root (or path ".")]
    (if (fs/directory? root)
      (let [files (->> (fs/glob root (str "**/" pattern))
                       (filter fs/regular-file?)
                       (map #(str (fs/absolutize %)))
                       (sort)
                       (take 100))
            output (str/join "\n" files)]
        {:content [{:type :text :text (if (empty? output)
                                        (str "No files matching '" pattern "' found.")
                                        output)}]
         :details {:count (count files)}
         :is-error false})
      {:content [{:type :text :text (str "Error: Invalid root directory " root)}]
       :is-error true})))

(def tool-definition
  {:name "find"
   :label "find"
   :description "Find files by name pattern recursively. Results are limited to 100 entries."
   :execute execute
   :input-schema {:type "object"
                  :properties {:path {:type "string" :description "Root directory to start search"}
                               :pattern {:type "string" :description "Filename pattern to search for (supports * wildcard)"}}
                  :required ["pattern"]}})
