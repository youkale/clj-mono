(ns mono.tui.autocomplete
  (:require [clojure.string :as str])
  (:import (org.jline.reader Candidate Completer)))

(defn fuzzy-match?
  "Check if query matches target using fuzzy matching (characters in order)."
  [query target]
  (if (str/blank? query)
    true
    (let [query (str/lower-case query)
          target (str/lower-case target)]
      (loop [q query
             t target]
        (cond
          (empty? q) true
          (empty? t) false
          (= (first q) (first t)) (recur (rest q) (rest t))
          :else (recur q (rest t)))))))

(defn score-match
  "Simple scoring for fuzzy match. Higher is better."
  [query target]
  (if (str/blank? query)
    1.0
    (let [query (str/lower-case query)
          target (str/lower-case target)]
      (if (str/includes? target query)
        (+ 100.0 (/ 1.0 (inc (str/index-of target query)))) ; Prefer prefix/exact match
        (if (fuzzy-match? query target)
          (let [len-diff (- (count target) (count query))]
            (/ 10.0 (inc len-diff)))
          0.0)))))

(defn filter-suggestions
  "Filter and sort suggestions based on query."
  [query suggestions]
  (->> suggestions
       (map (fn [s] {:text s :score (score-match query s)}))
       (filter #(> (:score %) 0))
       (sort-by :score >)
       (map :text)))

(defn make-completer
  "Create a JLine completer based on a function that provides suggestions.
   The function should take [line-content current-word]."
  [get-suggestions-fn]
  (reify Completer
    (complete [_ _reader line candidates]
      (let [line-content (.line line)
            word (.word line)
            suggestions (get-suggestions-fn line-content word)
            matches (filter-suggestions word suggestions)]
        (doseq [match matches]
          (.add candidates (Candidate. match)))))))
