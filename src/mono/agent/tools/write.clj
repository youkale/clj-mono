(ns mono.agent.tools.write
  (:require [clojure.java.io :as io]))

(defn execute
  [tool-id {:keys [path content]}]
  (try
    (let [file (io/file path)]
      (io/make-parents file)
      (spit file content)
      {:content [{:type :text :text (str "Successfully wrote to " path)}]
       :details {:bytes (count (.getBytes content "UTF-8"))}
       :is-error false})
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
