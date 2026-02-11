(ns mono.ai.utils.sse
  (:require [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]))

(defn parse-sse-stream
  "Reads an InputStream and invokes on-event for each completed SSE message."
  [input-stream on-event]
  (with-open [reader (io/reader input-stream)]
    (loop [lines (line-seq reader)
           current-event nil]
      (when-let [line (first lines)]
        (let [trimmed (str/trim line)]
          (cond
            (str/blank? trimmed)
            (do
              (when current-event
                (try
                  (on-event current-event)
                  (catch Exception e
                    (log/error e "Error in SSE event handler" {:event current-event}))))
              (recur (rest lines) nil))

            (str/starts-with? trimmed "event:")
            (recur (rest lines) (assoc (or current-event {}) :event (str/trim (subs trimmed 6))))

            (str/starts-with? trimmed "data:")
            (let [data-str (str/trim (subs trimmed 5))
                  data (try (json/parse-string data-str true)
                            (catch Exception _ data-str))
                  event (assoc (or current-event {}) :data data)]
              (try
                (on-event event)
                (catch Exception e
                  (log/error e "Error in SSE event handler" {:data-str data-str})))
              (recur (rest lines) nil))

            :else
            (recur (rest lines) current-event)))))))
