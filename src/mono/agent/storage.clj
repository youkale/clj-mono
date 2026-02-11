(ns mono.agent.storage
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(def config-dir (str (System/getProperty "user.home") "/.mono"))

(defn ensure-config-dir! []
  (fs/create-dirs config-dir))

(defn- get-file [filename]
  (str config-dir "/" filename))

(defn save-edn! [filename data]
  (ensure-config-dir!)
  (spit (get-file filename) (pr-str data)))

(defn save-json! [file data]
  (when-let [p (fs/parent file)]
    (fs/create-dirs p))
  (spit file (json/generate-string data {:pretty true})))

(defn load-edn [filename]
  (let [file (get-file filename)]
    (when (fs/exists? file)
      (try
        (edn/read-string (slurp file))
        (catch Exception _ nil)))))

(defn load-json [file]
  (when (fs/exists? file)
    (try
      (json/parse-string (slurp file) true)
      (catch Exception _ nil))))

;; Auth Storage
(defn save-api-keys! [keys]
  (save-edn! "keys.edn" keys))

(defn load-api-keys []
  (load-edn "keys.edn"))

;; Settings
(defn save-settings! [settings]
  (save-edn! "settings.edn" settings))

(defn load-settings []
  (load-edn "settings.edn"))

;; Local Settings
(def local-config-path ".mono/settings.local.json")

(defn load-local-settings []
  (load-json local-config-path))

(defn save-local-settings! [settings]
  (save-json! local-config-path settings))

(defn update-local-permissions! [permission-str]
  (let [current (or (load-local-settings) {})
        updated (update-in current [:permissions :allow] (fnil conj []) permission-str)]
    (save-local-settings! updated)))


;; Sessions
(defn- ensure-sessions-dir! []
  (fs/create-dirs (str config-dir "/sessions")))

(defn save-session! [id session]
  (ensure-sessions-dir!)
  (save-edn! (str "sessions/" id ".edn") session))

(defn load-session [id]
  (load-edn (str "sessions/" id ".edn")))

(defn list-sessions []
  (let [dir (str config-dir "/sessions")]
    (if (fs/exists? dir)
      (->> (fs/list-dir dir)
           (filter #(str/ends-with? (fs/file-name %) ".edn"))
           (mapv (fn [path]
                   (let [name (fs/file-name path)
                         id   (str/replace name #"\.edn$" "")]
                     {:id id :file (fs/file path)}))))
      [])))
