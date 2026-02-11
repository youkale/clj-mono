(ns mono.agent.tools.ls
  (:require [babashka.fs :as fs]
            [clojure.string :as str]))

(defn- format-entry [path]
  (let [name  (fs/file-name path)
        is-dir (fs/directory? path)]
    (str (if is-dir "[DIR] " "      ") name)))

(defn execute
  "列出目录中的文件和子目录。"
  [_ {:keys [path]} & [options]]
  (let [path (or path ".")]
    (if (fs/directory? path)
      (let [entries (sort-by fs/file-name (fs/list-dir path))
            output  (str/join "\n" (map format-entry entries))]
        {:content [{:type :text :text (if (empty? output) "(Empty directory)" output)}]
         :details {:count (count entries)}
         :is-error false})
      {:content [{:type :text :text (str "Error: Cannot read directory at " path)}]
       :is-error true})))

(def tool-definition
  {:name "ls"
   :label "ls"
   :description "List files and directories in a given path. Defaults to current directory."
   :execute execute
   :input-schema {:type "object"
                  :properties {:path {:type "string" :description "Absolute or relative path to directory"}}
                  :required []}})
