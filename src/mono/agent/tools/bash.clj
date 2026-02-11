(ns mono.agent.tools.bash
  (:require [babashka.process :as p]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]))

(def MAX-LINES 500)
(def MAX-BYTES (* 30 1024))

(defn- truncate-tail [text]
  (let [lines (str/split-lines text)
        line-count (count lines)
        truncated-lines (take-last MAX-LINES lines)
        result (str/join "\n" truncated-lines)
        bytes (.getBytes result "UTF-8")]
    (if (or (> line-count MAX-LINES) (> (count bytes) MAX-BYTES))
      {:content (str "[... Output truncated]\n\n" result)
       :truncated true}
      {:content result
       :truncated false})))

(defn- stream-to-atom! [stream output-atom on-chunk]
  (with-open [reader (io/reader stream)]
    (let [buffer (char-array 1024)
          chunks (take-while some?
                             (repeatedly (fn []
                                           (let [n (.read reader buffer)]
                                             (when (pos? n)
                                               (String. buffer 0 n))))))]
      (run! (fn [chunk]
              (swap! output-atom str chunk)
              (when on-chunk (on-chunk chunk)))
            chunks))))

(defn execute
  [tool-id {:keys [command timeout] :as args} & [options]]
  (when (nil? command)
    (log/error "Bash tool received nil command. Arguments:" (pr-str args)))
  (cond
    (str/blank? command)
    {:content [{:type :text :text "Error: No command provided"}]
     :is-error true}

    :else
    (let [on-event (:on-event options)
          output-atom (atom "")
          on-chunk (fn [chunk]
                     (when on-event
                       (on-event {:type :tool-output
                                  :tool-id tool-id
                                  :delta chunk})))]
      (try
        (let [proc (p/process ["/bin/bash" "-c" command]
                              {:dir (System/getProperty "user.dir")
                               :err :out})
              f (future (stream-to-atom! (:out proc) output-atom on-chunk))
              res (if (and timeout (> timeout 0))
                    (deref proc (* timeout 1000) :timeout)
                    @proc)]
          (if (= res :timeout)
            (do
              (p/destroy-tree proc)
              (future-cancel f)
              {:content  [{:type :text :text (str "Command timed out after " timeout " seconds")}]
               :is-error true})
            (let [exit-code (:exit res)
                  _ (deref f 1000 :timeout)
                  combined @output-atom
                  {:keys [content truncated]} (truncate-tail combined)]
              (if (zero? exit-code)
                {:content  [{:type :text :text content}]
                 :details  {:exit-code exit-code :truncated truncated}
                 :is-error false}
                {:content  [{:type :text :text (str content "\n\nCommand exited with code " exit-code)}]
                 :is-error true}))))
        (catch Exception e
          (log/error (str "Bash execution error: " (ex-message e)))
          {:content [{:type :text :text (str "Error: " (ex-message e))}]
           :is-error true})))))

(def tool-definition
  {:name "bash"
   :label "bash"
   :description "Execute a bash command in the current working directory. Returns stdout and stderr. Use timeout for long-running commands."
   :execute execute
   :input-schema {:type "object"
                  :properties {:command {:type "string" :description "The command to run"}
                               :timeout {:type "number" :description "Timeout in seconds"}}
                  :required ["command"]}})
