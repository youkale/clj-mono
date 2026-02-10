(ns mono.agent.tools.bash
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [mono.logger :as log])
  (:import [java.util.concurrent TimeUnit]))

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

(defn execute
  [tool-id {:keys [command timeout]}]
  (let [pb (ProcessBuilder. ["/bin/bash" "-c" command])
        ;; Using current directory as default.
        ;; In a real app, this should be configurable.
        _ (.directory pb (io/file (System/getProperty "user.dir")))
        process (.start pb)
        stdout (.getInputStream process)
        stderr (.getErrorStream process)
        exit-code-atom (atom nil)]

    (try
      (let [completed (if (and timeout (> timeout 0))
                        (.waitFor process timeout TimeUnit/SECONDS)
                        (do (.waitFor process) true))]

        (if completed
          (let [out-str (slurp stdout)
                err-str (slurp stderr)
                combined (str out-str err-str)
                exit-code (.exitValue process)
                {:keys [content truncated]} (truncate-tail combined)]
            (if (zero? exit-code)
              {:content [{:type :text :text content}]
               :details {:exit-code exit-code :truncated truncated}
               :is-error false}
              {:content [{:type :text :text (str content "\n\nCommand exited with code " exit-code)}]
               :is-error true}))
          (do
            (.destroyForcibly process)
            {:content [{:type :text :text (str "Command timed out after " timeout " seconds")}]
             :is-error true})))
      (catch Exception e
        (log/error "Bash execution error:" (ex-message e))
        {:content [{:type :text :text (str "Error: " (ex-message e))}]
         :is-error true}))))

(def tool-definition
  {:name "bash"
   :label "bash"
   :description "Execute a bash command in the current working directory. Returns stdout and stderr. Use timeout for long-running commands."
   :execute execute
   :input-schema {:type "object"
                  :properties {:command {:type "string" :description "The command to run"}
                               :timeout {:type "number" :description "Timeout in seconds"}}
                  :required ["command"]}})
