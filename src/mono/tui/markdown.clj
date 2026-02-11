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

(defn- highlight-clojure [line]
  (-> line
      ;; Brackets first to avoid matching ANSI escape codes added later
      (str/replace #"([\[\]\(\)\{\}])" (str (color/get-ansi :cyan) "$1" color/RESET))
      ;; Keywords
      (str/replace #"(:[a-zA-Z0-9\-\/\.\?]+)" (str (color/get-ansi :magenta) "$1" color/RESET))
      ;; Built-ins / Special forms
      (str/replace #"\b(def|defn|defonce|let|if|when|cond|loop|recur|fn|quote|var|set!|do|ns|require|use|import|refer)\b"
                   (str (color/get-ansi :br-yellow) "$1" color/RESET))))

(defn- highlight-code [line lang]
  (case (str/lower-case (or lang ""))
    "clojure" (highlight-clojure line)
    "clj" (highlight-clojure line)
    (str (color/get-ansi :dim) line color/RESET)))

;; --- Table rendering ---

(defn- parse-table-cells [line]
  (-> line
      str/trim
      (str/replace #"^\||\|$" "")
      (str/split #"\|")
      (->> (mapv str/trim))))

(defn- separator-row? [cells]
  (every? #(re-matches #":?-+:?" %) cells))

(defn- cell-alignment [sep-cell]
  (let [s (str/trim sep-cell)]
    (cond
      (and (str/starts-with? s ":") (str/ends-with? s ":")) :center
      (str/ends-with? s ":") :right
      :else :left)))

(defn- pad-str [n] (apply str (repeat n " ")))

(defn- pad-cell [text width alignment]
  (let [visible-len (count (color/strip-ansi text))
        padding     (max 0 (- width visible-len))]
    (case alignment
      :right  (str (pad-str padding) text)
      :center (let [lp (quot padding 2) rp (- padding lp)]
                (str (pad-str lp) text (pad-str rp)))
      (str text (pad-str padding)))))

(defn- process-inline [cell]
  (let [bold   (color/get-ansi :bold)
        italic (color/get-ansi :italic)
        cyan   (color/get-ansi :cyan)
        reset  color/RESET]
    (-> cell
        (str/replace #"\*\*\*(.*?)\*\*\*" (str bold italic "$1" reset))
        (str/replace #"\*\*(.*?)\*\*"     (str bold "$1" reset))
        (str/replace #"\*(.*?)\*"         (str italic "$1" reset))
        (str/replace #"`(.*?)`"           (str cyan "$1" reset)))))

(defn- render-table [rows]
  (when (>= (count rows) 2)
    (let [all-cells    (mapv parse-table-cells rows)
          header-cells (first all-cells)
          sep-cells    (second all-cells)
          data-cells   (drop 2 all-cells)]
      (when (separator-row? sep-cells)
        (let [bold        (color/get-ansi :bold)
              reset       color/RESET
              alignments  (mapv cell-alignment sep-cells)
              col-count   (count header-cells)
              proc-header (mapv process-inline header-cells)
              proc-data   (mapv #(mapv process-inline %) data-cells)
              all-proc    (cons proc-header proc-data)
              col-widths  (mapv (fn [i]
                                  (apply max 1 (map #(count (color/strip-ansi (nth % i ""))) all-proc)))
                                (range col-count))
              hline       (fn [l m r]
                            (str l (str/join m (map #(apply str (repeat (+ % 2) "─")) col-widths)) r))
              render-row  (fn [cells header?]
                            (str "│"
                                 (str/join "│"
                                           (map-indexed
                                            (fn [i cell]
                                              (let [padded (pad-cell cell (nth col-widths i) (nth alignments i :left))]
                                                (str " " (if header? (str bold padded reset) padded) " ")))
                                            cells))
                                 "│"))]
          (concat
           [(hline "┌" "┬" "┐")
            (render-row proc-header true)
            (hline "├" "┼" "┤")]
           (map #(render-row % false) proc-data)
           [(hline "└" "┴" "┘")]))))))

;; --- Main renderer ---

(defn render-markdown [md width]
  (let [lines   (str/split-lines md)
        bold    (color/get-ansi :bold)
        italic  (color/get-ansi :italic)
        cyan    (color/get-ansi :cyan)
        yellow  (color/get-ansi :yellow)
        magenta (color/get-ansi :magenta)
        reset   color/RESET
        flush-table (fn [res rows]
                      (if (seq rows)
                        (into res (or (render-table rows) rows))
                        res))]
    (loop [remaining  lines
           result     []
           in-code?   false
           lang       nil
           table-rows []]
      (if (empty? remaining)
        (flush-table result table-rows)
        (let [line             (first remaining)
              code-block-match (re-find #"^```(\w*)" line)
              is-table-line?   (str/starts-with? (str/trim line) "|")]
          (cond
            ;; Leaving table context: flush accumulated rows, re-process current line
            (and (seq table-rows) (not is-table-line?))
            (recur remaining (flush-table result table-rows) in-code? lang [])

            ;; Toggle code block
            code-block-match
            (let [new-in-code? (not in-code?)
                  new-lang     (if new-in-code? (second code-block-match) nil)]
              (recur (rest remaining)
                     (conj result (str (color/get-ansi :grey) " --- " (if new-in-code? (str "Code: " new-lang) "End Code") " --- " reset))
                     new-in-code? new-lang table-rows))

            ;; Inside code block
            in-code?
            (recur (rest remaining)
                   (conj result (highlight-code line lang))
                   in-code? lang table-rows)

            ;; Accumulate table row
            is-table-line?
            (recur (rest remaining) result in-code? lang (conj table-rows line))

            ;; Normal line
            :else
            (let [processed (-> line
                                ;; Headers
                                (str/replace #"^# (.*)"   (str magenta bold "# $1"   reset))
                                (str/replace #"^## (.*)"  (str magenta bold "## $1"  reset))
                                (str/replace #"^### (.*)" (str magenta bold "### $1" reset))
                                ;; List items first: eliminate leading * before italic regex runs
                                (str/replace #"^(\s*)[*-]\s+(.*)" (str "$1" yellow "• " reset "$2"))
                                ;; Bold + Italic (*** must come before ** and *)
                                (str/replace #"\*\*\*(.*?)\*\*\*" (str bold italic "$1" reset))
                                ;; Bold
                                (str/replace #"\*\*(.*?)\*\*" (str bold "$1" reset))
                                ;; Italic
                                (str/replace #"\*(.*?)\*" (str italic "$1" reset))
                                ;; Inline Code
                                (str/replace #"`(.*?)`" (str cyan "$1" reset)))]
              (recur (rest remaining)
                     (into result (wrap-line processed width))
                     in-code? lang table-rows))))))))
