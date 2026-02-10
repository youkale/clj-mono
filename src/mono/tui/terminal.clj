(ns mono.tui.terminal
  (:require [clojure.string :as str]
            [mono.tui.color :as color])
  (:import [org.fusesource.jansi AnsiConsole]))

(def ESC color/ESC)

(defn cursor-up [n] (when (> n 0) (print (str ESC n "A"))))
(defn cursor-down [n] (when (> n 0) (print (str ESC n "B"))))
(defn cursor-to-column [n] (print (str ESC n "G")))
(defn clear-line [] (print (str ESC "2K")))
(defn clear-to-end [] (print (str ESC "0J")))
(defn hide-cursor [] (print (str ESC "?25l")))
(defn show-cursor [] (print (str ESC "?25h")))
(defn save-cursor [] (print (str ESC "s")))
(defn restore-cursor [] (print (str ESC "u")))

(defn flush-terminal [] (flush))

(defn get-terminal-width []
  (try
    (let [width (AnsiConsole/getTerminalWidth)]
      (if (pos? width) width 80))
    (catch Exception _
      ;; Fallback to tput if Jansi fails
      (try
        (let [pb (ProcessBuilder. ["tput" "cols"])
              p (.start pb)]
          (if (zero? (.waitFor p))
            (Integer/parseInt (str/trim (slurp (.getInputStream p))))
            80))
        (catch Exception _ 80)))))
