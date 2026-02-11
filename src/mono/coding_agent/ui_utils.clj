(ns mono.coding-agent.ui-utils
  (:require [clojure.string :as str]
            [mono.tui.color :as color]
            [mono.tui.terminal :as term]))

(def compact-max-lines 5)
(def tool-output-prefix "  ⎿  ")
(def tool-output-prefix-width (count (color/strip-ansi tool-output-prefix)))

(defn output-width []
  (max 1 (- (term/get-terminal-width) tool-output-prefix-width)))

(defn compact-line-limit []
  (let [height (term/get-terminal-height)
        available (max 1 (- height 6))]
    (min compact-max-lines available)))

(defn wrap-line [s width]
  (if (str/blank? s)
    [""]
    (->> s
         (partition-all (max 1 width))
         (map #(apply str %)))))

(defn wrap-lines [lines width]
  (mapcat #(wrap-line % width) lines))

(defn format-tool-line [line]
  (str "  " (color/get-ansi :grey) "⎿  " color/RESET line))

(defn grey [s]
  (str (color/get-ansi :grey) s color/RESET))

(defn format-api-field [label value]
  (str "  " (grey (str label ": ")) value))

(defn format-api-summary-lines [title m]
  (let [{:keys [provider model message-length tool-count duration-ms usage]} m
        usage-str (when usage
                    (str "input " (get usage :input) ", output " (get usage :output)))]
    (keep identity
          [(str (grey "• ") title)
           (when provider     (format-api-field "provider" provider))
           (when model        (format-api-field "model" model))
           (when message-length (format-api-field "messages" message-length))
           (when tool-count   (format-api-field "tools" tool-count))
           (when duration-ms  (format-api-field "duration" (str duration-ms "ms")))
           (when usage-str    (format-api-field "usage" usage-str))])))

(defn print-separator [label color-key]
  (let [width      (term/get-terminal-width)
        label-str  (str "  " label "  ")
        label-len  (count label-str)
        total      (max 0 (- width label-len))
        left-n     (quot total 2)
        right-n    (- total left-n)
        left       (apply str (repeat left-n "─"))
        right      (apply str (repeat right-n "─"))]
    (println (str "\n" (color/get-ansi color-key) left label-str right color/RESET))))
