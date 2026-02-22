(ns mono.agent.skills
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clojure.tools.logging :as log]))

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
      (log/warn "Invalid skill name: " skill-name " - matches must be [a-z0-9-]+"))))

(defn parse-skill-file
  "解析单个 skill markdown 文件，返回 skill map 或 nil。"
  [path]
  (try
    (let [content      (slurp (str path))
          filename     (fs/file-name path)
          default-name (str/replace filename #"\.(md|SKILL\.md)$" "")
          {:keys [header body]} (extract-front-matter content)
          metadata     (parse-header header)
          validated    (validate-skill default-name metadata)]
      (when validated
        {:name                     (get validated "name")
         :description              (get validated "description" "")
         :disable-model-invocation (= "true" (get validated "disable-model-invocation"))
         :content                  body}))
    (catch Exception e
      (log/error "Error parsing skill file " (str path) ": " (ex-message e)))))

(defn- find-skill-files [dir]
  (if (fs/directory? dir)
    (->> (fs/glob dir "**/*.md")
         (filter fs/regular-file?))
    []))

(defn load-skills
  "从标准目录加载所有 skill 文件，返回 {skill-name skill-map} map。
   扫描路径：~/.mono/agent/skills/ 和 .mono/skills/（当前目录）。"
  []
  (let [user-home (System/getProperty "user.home")
        dirs [(str user-home "/.mono/agent/skills")
              ".mono/skills"]
        all-files (mapcat find-skill-files dirs)]
    (log/debug "Scanning skill directories: " (str/join ", " dirs))
    (->> all-files
         (keep parse-skill-file)
         (reduce (fn [acc skill]
                   (assoc acc (:name skill) skill))
                 {}))))
