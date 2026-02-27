(ns mono.agent.tools.utils
  (:require [babashka.fs :as fs]
            [clojure.string :as str]))

(defn- normalize-path
  "将路径归一化为相对于 CWD 的相对路径。
   若路径逃出 CWD（以 .. 开头），则保留绝对路径，
   使其无法被 Read(**) 等通配符规则匹配。"
  [path]
  (try
    (let [cwd    ^java.nio.file.Path (fs/absolutize (fs/path (System/getProperty "user.dir")))
          target ^java.nio.file.Path (fs/absolutize (fs/path path))
          rel    (str (.relativize cwd target))]
      (cond
        (str/starts-with? rel "..") (str (fs/absolutize (fs/path path)))
        (str/blank? rel)            "."
        :else                       rel))
    (catch Exception _ path)))

(def ^:private tool-label-dispatch
  {"bash"      (fn [args] (if-let [cmd (:command args)] (str "Bash(" cmd ")") "Bash"))
   "read"      (fn [args] (if-let [path (:path args)] (str "Read(" (normalize-path path) ")") "Read"))
   "write"     (fn [args] (if-let [path (:path args)] (str "Write(" (normalize-path path) ")") "Write"))
   "edit"      (fn [args] (if-let [path (:path args)] (str "Edit(" (normalize-path path) ")") "Edit"))
   "edit_diff" (fn [args] (if-let [path (:path args)] (str "Edit-diff(" (normalize-path path) ")") "Edit-diff"))
   "glob"      (fn [args] (if-let [pattern (:pattern args)] (str "Glob(" pattern ")") "Glob"))
   "grep"      (fn [args] (if-let [pattern (:pattern args)] (str "Grep(" pattern ")") "Grep"))
   "ls"        (fn [args] (if-let [path (:path args)] (str "Ls(" (normalize-path path) ")") "Ls"))
   "find"      (fn [args] (if-let [path (:path args)] (str "Find(" (normalize-path path) ")") "Find"))
   "plan"      (constantly "Plan")
   "question"  (constantly "Question")
   "todo"      (constantly "Todo")
   "webfetch"  (fn [args] (if-let [url (:url args)] (str "Webfetch(" url ")") "Webfetch"))
   "follow-up" (constantly "Follow-up")})

(defn format-tool-label [tool-name args]
  (if-let [formatter (get tool-label-dispatch tool-name)]
    (formatter args)
    (str (clojure.string/capitalize tool-name))))

(defn tool-definition->llm
  "Converts internal tool definition to LLM-compatible format (Anthropic style)."
  [tool]
  {:name (:name tool)
   :description (:description tool)
   :input_schema (or (:input-schema tool)
                    ;; Default schema if not provided
                    {:type "object"
                     :properties {}
                     :required []})})
