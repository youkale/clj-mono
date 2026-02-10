(ns mono.tui.markdown
  (:require [clojure.string :as str]
            [mono.tui.color :as color]))

(defn wrap-line [line width]
  (if (<= (count (color/strip-ansi line)) width)
    [line]
    (let [words (str/split line #"\s+")
          result (reduce (fn [acc word]
                           (let [current-line (last acc)
                                 clean-line (color/strip-ansi current-line)
                                 clean-word (color/strip-ansi word)]
                             (if (or (empty? current-line)
                                     (<= (+ (count clean-line) 1 (count clean-word)) width))
                               (conj (vec (butlast acc)) (if (empty? current-line) word (str current-line " " word)))
                               (conj acc word))))
                         [""]
                         words)]
      result)))

(defn render-markdown [md width]
  (let [lines (str/split-lines md)
        bold (color/get-ansi :bold)
        italic (color/get-ansi :italic)
        cyan (color/get-ansi :cyan)
        yellow (color/get-ansi :yellow)
        magenta (color/get-ansi :magenta)
        reset color/RESET]
    (flatten
     (for [line lines]
       (let [processed (-> line
                           ;; Headers
                           (str/replace #"^# (.*)" (str magenta bold "# $1" reset))
                           (str/replace #"^## (.*)" (str magenta bold "## $1" reset))
                           (str/replace #"^### (.*)" (str magenta bold "### $1" reset))
                           ;; Bold
                           (str/replace #"\*\*(.*?)\*\*" (str bold "$1" reset))
                           ;; Italic
                           (str/replace #"\*(.*?)\*" (str italic "$1" reset))
                           ;; Inline Code
                           (str/replace #"`(.*?)`" (str cyan "$1" reset))
                           ;; List items
                           (str/replace #"^(\s*)[*-] (.*)" (str "$1" yellow "• " reset "$2")))]
         (wrap-line processed width))))))
