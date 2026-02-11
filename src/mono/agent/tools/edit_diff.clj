(ns mono.agent.tools.edit-diff
  (:require [babashka.fs :as fs]
            [clojure.string :as str]))

(defn- apply-diff [content search-replace-blocks]
  (reduce (fn [acc-content {:keys [search replace]}]
            (if (empty? search)
              acc-content
              (let [idx (str/index-of acc-content search)]
                (if idx
                  (str (subs acc-content 0 idx)
                       replace
                       (subs acc-content (+ idx (count search))))
                  (throw (Exception. (str "Search block not found: " (subs search 0 (min 50 (count search))) "...")))))))
          content
          search-replace-blocks))

(defn- parse-blocks [diff-text]
  (let [lines (str/split-lines diff-text)]
    (loop [remaining lines
           blocks []
           current-search []
           current-replace []
           state :idle]
      (if (empty? remaining)
        blocks
        (let [line (first remaining)]
          (cond
            (str/starts-with? line "<<<<<<< SEARCH")
            (recur (rest remaining) blocks [] [] :search)

            (str/starts-with? line "=======")
            (recur (rest remaining) blocks current-search [] :replace)

            (str/starts-with? line ">>>>>>> REPLACE")
            (recur (rest remaining)
                   (conj blocks {:search (str/join "\n" current-search)
                                 :replace (str/join "\n" current-replace)})
                   [] [] :idle)

            (= state :search)
            (recur (rest remaining) blocks (conj current-search line) current-replace :search)

            ( = state :replace)
            (recur (rest remaining) blocks current-search (conj current-replace line) :replace)

            :else
            (recur (rest remaining) blocks [] [] state)))))))

(defn execute
  [_ {:keys [path diff]} & [options]]
  (try
    (if (and (fs/regular-file? path) (fs/readable? path))
        (let [content (slurp path)
              blocks (parse-blocks diff)
              new-content (apply-diff content blocks)]
          (if (= content new-content)
            {:content [{:type :text :text "No changes applied (content is already up to date)."}]
             :is-error false}
            (do
              (spit path new-content)
              {:content [{:type :text :text (str "Successfully applied " (count blocks) " change(s) to " path)}]
               :details {:blocks-applied (count blocks)}
               :is-error false})))
        {:content [{:type :text :text (str "Error: Cannot read/find file at " path)}]
         :is-error true})
    (catch Exception e
      {:content [{:type :text :text (str "Diff apply error: " (.getMessage e))}]
       :is-error true})))

(def tool-definition
  {:name "edit_diff"
   :label "edit-diff"
   :description "Apply precise changes using SEARCH/REPLACE blocks.
Format:
<<<<<<< SEARCH
[old code]
=======
[new code]
>>>>>>> REPLACE"
   :execute execute
   :input-schema {:type "object"
                  :properties {:path {:type "string" :description "Absolute path to file"}
                               :diff {:type "string" :description "One or more SEARCH/REPLACE blocks"}}
                  :required ["path" "diff"]}})
