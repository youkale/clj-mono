(ns mono.agent.extensions.file-backup
  (:require [babashka.fs :as fs]
            [clojure.tools.logging :as log]
            [mono.agent.event-bus :as bus]))

(defn- backup-file! [path]
  (when (fs/exists? path)
    (let [backup-path (str path ".bak")]
      (log/info "Backing up" path "to" backup-path)
      (fs/copy path backup-path {:replace-existing true}))))

(defn- on-tool-call-handler [event]
  (when (and (not (:intercepted? event))
             (= (:tool-name event) "write"))
    (when-let [path (get-in event [:arguments :path])]
      (backup-file! path))))

(defn init! []
  (bus/subscribe! :tool-execution-start
                  on-tool-call-handler
                  {:priority 10 :id "file-backup"})
  (log/info "File Backup extension initialized"))
