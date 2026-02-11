(ns mono.tui.components
  (:require [clojure.string :as str]
            [mono.tui.color :as color]
            [mono.tui.markdown :as md]
            [mono.tui.protocols :refer [TUIComponent]]))

(defrecord TextComponent [text style]
  TUIComponent
  (render [_ width]
    (let [lines (str/split-lines text)
          style-code (if (keyword? style) (color/get-ansi style) (or style ""))]
      (flatten
       (for [line lines]
         (let [wrapped (md/wrap-line line width)]
           (map #(str style-code % color/RESET) wrapped)))))))

(defrecord MarkdownComponent [text]
  TUIComponent
  (render [_ width]
    (md/render-markdown text width)))

(def spinner-frames ["⠋" "⠙" "⠹" "⠸" "⠼" "⠴" "⠦" "⠧" "⠇" "⠏"])

(defrecord SpinnerComponent [label frame-atom style]
  TUIComponent
  (render [_ width]
    (let [frame (get spinner-frames (mod @frame-atom (count spinner-frames)))
          style-code (if (keyword? style) (color/get-ansi style) (or style (color/get-ansi :blue)))]
      [(str style-code frame " " color/RESET label)])))

(defn make-text [text & [style]]
  (->TextComponent text style))

(defn make-markdown [text]
  (->MarkdownComponent text))

(defn make-spinner [label frame-atom & [style]]
  (->SpinnerComponent label frame-atom style))
