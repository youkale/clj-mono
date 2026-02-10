(ns mono.coding-agent.skills
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [mono.logger :as logger]))

(defn- extract-front-matter [content]
  (let [pattern #"(?s)^---\s*\n(.*?)\n---\s*\n(.*)"
        matcher (re-matcher pattern content)]
    (if (.find matcher)
      {:header (.group matcher 1)
       :body   (str/trim (.group matcher 2))}
      {:header nil
       :body   content})))

(defn- parse-header-line [line]
  (let [[k v] (some-> line (str/split #":" 2))]
    (when (and k v)
      [(str/trim k) (str/trim v)])))

(defn- parse-header [header-str]
  (if-not header-str
    {}
    (into {}
          (keep parse-header-line (str/split-lines header-str)))))

(defn- validate-skill [name metadata]
  (let [skill-name (or (get metadata "name") name)]
    (if (re-matches #"[a-z0-9-]+" (str skill-name))
      (assoc metadata "name" skill-name)
      (do
        (logger/warn "Invalid skill name:" skill-name " - matches must be [a-z0-9-]+")
        nil))))

(defn parse-skill-file [file]
  (try
    (let [content (slurp file)
          filename (.getName file)
          default-name (str/replace filename #"\.(md|SKILL\.md)$" "")
          {:keys [header body]} (extract-front-matter content)
          metadata (parse-header header)
          validated (validate-skill default-name metadata)]
      (when validated
        {:name                     (get validated "name")
         :description              (get validated "description" "")
         :disable-model-invocation (= "true" (get validated "disable-model-invocation"))
         :content                  body}))
    (catch Exception e
      (logger/error "Error parsing skill file" (.getPath file) ":" (ex-message e)))))

(defn- find-skill-files [dir]
  (let [directory (io/file dir)]
    (if (and (.exists directory) (.isDirectory directory))
      (->> (file-seq directory)
           (filter #(and (.isFile %) (re-find #"(?i)\.(md|SKILL\.md)$" (.getName %)))))
      [])))

(defn load-skills []
  (let [user-home (System/getProperty "user.home")
        dirs [(str user-home "/.mono/agent/skills")
              ".mono/skills"]
        all-files (mapcat find-skill-files dirs)]
    (logger/debug "Scanning skill directories:" (str/join ", " dirs))
    (->> all-files
         (keep parse-skill-file)
         (reduce (fn [acc skill]
                   (assoc acc (:name skill) skill))
                 {}))))
