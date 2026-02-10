(ns mono.coding-agent.slash-commands
  (:require [clojure.string :as str]
            [mono.logger :as logger]))

(defn- format-skill-xml [skill args]
  (str "<skill name=\"" (:name skill) "\">\n"
       (when (not (str/blank? args))
         (str "<args>\n" args "\n</args>\n"))
       "\n"
       (:content skill)
       "\n</skill>"))

(defn- handle-skill-command [skills-map input]
  (let [match (re-find #"^/skill:([a-z0-9-]+)(?:\s+(.*))?$" input)]
    (if match
      (let [[_ name args] match
            skill (get skills-map name)]
        (if skill
          (do
            (logger/info "Expanding skill:" name)
            (format-skill-xml skill (or args "")))
          (do
            (logger/warn "Skill not found:" name)
            input)))
      input)))

(defn- handle-built-in-commands [input]
  ;; Placeholder for /settings, /model etc.
  ;; For now, just return as is if not matched
  (cond
    (str/starts-with? input "/settings")
    (do (logger/info "Command /settings triggered (not yet fully implemented)") input)

    (str/starts-with? input "/model")
    (do (logger/info "Command /model triggered (not yet fully implemented)") input)

    :else input))

(defn process-user-input [skills-map input]
  (if (str/starts-with? input "/")
    (let [processed (handle-skill-command skills-map input)]
      (if (= processed input)
        (handle-built-in-commands input)
        processed))
    input))
