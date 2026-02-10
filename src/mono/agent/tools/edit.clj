(ns mono.agent.tools.edit
  (:require [clojure.java.io :as io]
            [clojure.string :as str]))

(defn- count-occurrences [text pattern]
  (if (empty? pattern)
    0
    (loop [count 0
           idx 0]
      (let [new-idx (.indexOf text pattern idx)]
        (if (>= new-idx 0)
          (recur (inc count) (+ new-idx (count pattern)))
          count)))))

(defn execute
  [tool-id {:keys [path old-string new-string replace-all] :or {replace-all false}}]
  (try
    (let [file (io/file path)]
      (if (and (.exists file) (.isFile file) (.canRead file))
        (let [content (slurp file)
              occ (count-occurrences content old-string)]
          (cond
            (zero? occ)
            {:content [{:type :text :text (str "Error: could not find old-string in " path)}]
             :is-error true}

            (and (not replace-all) (> occ 1))
            {:content [{:type :text :text (str "Error: old-string is not unique in " path ". " occ " occurrences found. Use replace-all or provide more context.")}]
             :is-error true}

            :else
            (let [new-content (if replace-all
                                (str/replace content old-string new-string)
                                (str/replace-first content old-string new-string))]
              (spit file new-content)
              {:content [{:type :text :text (str "Successfully edited " path)}]
               :details {:occurrences-replaced (if replace-all occ 1)}
               :is-error false})))
        {:content [{:type :text :text (str "Error: Cannot read/find file at " path)}]
         :is-error true}))
    (catch Exception e
      {:content [{:type :text :text (str "Edit error: " (.getMessage e))}]
       :is-error true})))

(def tool-definition
  {:name "edit"
   :label "edit"
   :description "Replace text in a file. old-string must be unique unless replace-all is true."
   :execute execute
   :input-schema {:type "object"
                  :properties {:path {:type "string" :description "Absolute path to file"}
                               :old-string {:type "string" :description "Text to replace"}
                               :new-string {:type "string" :description "New text"}
                               :replace-all {:type "boolean" :description "Replace all occurrences"}}
                  :required ["path" "old-string" "new-string"]}})
