(ns mono.ai.utils.sse
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [cheshire.core :as json]))

(defn parse-sse-stream
  "Reads an InputStream and invokes on-event for each completed SSE message."
  [input-stream on-event]
  (with-open [reader (io/reader input-stream)]
    (loop [lines (line-seq reader)
           current-event nil]
      (when-let [line (first lines)]
        (let [line (str/trim line)]
          (cond
            (str/blank? line)
            (do
              ;; Empty line signals end of an event
              (when current-event
                (on-event current-event))
              (recur (rest lines) nil))

            (str/starts-with? line "event:")
            (recur (rest lines) (assoc (or current-event {}) :event (str/trim (subs line 6))))

            (str/starts-with? line "data:")
            (let [data-str (str/trim (subs line 5))
                  data (try (json/parse-string data-str true)
                            (catch Exception _ data-str))]
              (recur (rest lines) (assoc (or current-event {}) :data data)))

            :else
            (recur (rest lines) current-event)))))))
