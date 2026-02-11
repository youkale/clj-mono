(ns mono.agent.tools.write
  (:require [babashka.fs :as fs]))

(defn execute
  "将内容写入文件，若父目录不存在则自动创建。"
  [tool-id {:keys [path content]} & [options]]
  (try
    (when-let [parent (fs/parent path)]
      (fs/create-dirs parent))
    (spit path content)
    {:content [{:type :text :text (str "Successfully wrote to " path)}]
     :details {:bytes (count (.getBytes ^String content "UTF-8"))}
     :is-error false}
    (catch Exception e
      {:content [{:type :text :text (str "Error writing to file: " (.getMessage e))}]
       :is-error true})))

(def tool-definition
  {:name "write"
   :label "write"
   :description "Write content to a file. Creates file and parent directories if they don't exist."
   :execute execute
   :input-schema {:type "object"
                  :properties {:path {:type "string" :description "Absolute path to file"}
                               :content {:type "string" :description "Content to write"}}
                  :required ["path" "content"]}})
