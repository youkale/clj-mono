(ns mono.agent.tools.read
  (:require [clojure.java.io :as io]
            [clojure.string :as str]))

(def MAX-LINES 500)
(def MAX-BYTES (* 30 1024))

(defn- truncate-text [text]
  (let [lines (str/split-lines text)
        line-count (count lines)
        truncated-lines (take MAX-LINES lines)
        result (str/join "\n" truncated-lines)
        bytes (.getBytes result "UTF-8")]
    (if (or (> line-count MAX-LINES) (> (count bytes) MAX-BYTES))
      {:content (str result "\n\n[Content truncated...]")
       :truncated true}
      {:content result
       :truncated false})))

(defn execute
  [tool-id {:keys [path offset limit]}]
  (let [file (io/file path)]
    (if (and (.exists file) (.isFile file) (.canRead file))
      (let [all-content (slurp file)
            all-lines (str/split-lines all-content)
            start (if offset (max 0 (dec offset)) 0)
            end (if limit (min (+ start limit) (count all-lines)) (count all-lines))
            selected-lines (subvec all-lines start end)
            joined (str/join "\n" selected-lines)
            {:keys [content truncated]} (truncate-text joined)]
        {:content [{:type :text :text content}]
         :details {:total-lines (count all-lines)
                   :truncated truncated}
         :is-error false})
      {:content [{:type :text :text (str "Error: Cannot read file at " path)}]
       :is-error true})))

(def tool-definition
  {:name "read"
   :label "read"
   :description "Read the contents of a file. Supports text files. Use offset/limit for large files."
   :execute execute
   :input-schema {:type "object"
                  :properties {:path {:type "string" :description "Absolute path to file"}
                               :offset {:type "number" :description "Line offset (1-indexed)"}
                               :limit {:type "number" :description "Max lines to read"}}
                  :required ["path"]}})
