(ns mono.ai.router
  "Multi-tier model routing — flash / default / thinking.
   Loads tier config from env vars and settings,
   estimates task complexity, selects appropriate model tier."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]))

;; ---------------------------------------------------------------------------
;; Model spec parsing
;; ---------------------------------------------------------------------------

(defn parse-model-spec
  "Parse a model spec string like 'provider/model-name' into a map.
   Returns {:id \"model-name\" :provider \"provider\"}.
   If no slash is present, returns {:id spec-str :provider nil}."
  [spec-str]
  (when (and spec-str (not (str/blank? spec-str)))
    (let [idx (str/index-of spec-str "/")]
      (if idx
        {:id       (subs spec-str (inc idx))
         :provider (subs spec-str 0 idx)}
        {:id spec-str :provider nil}))))

;; ---------------------------------------------------------------------------
;; Tier configuration
;; ---------------------------------------------------------------------------

(defn build-tier-config
  "Build tier config map from an explicit env-map and settings.
   env-map should contain string keys matching the MONO_* env var names.
   Returns {:flash {...} :default {...} :thinking {...}}.
   Each value is {:id model-id :provider provider-id} or nil."
  [env-map settings]
  (let [default-model    (or (get env-map "MONO_DEFAULT_MODEL")
                             (:default-model settings))
        default-provider (or (get env-map "MONO_DEFAULT_PROVIDER")
                             (:default-provider settings))
        flash-model      (get env-map "MONO_FLASH_MODEL")
        flash-provider   (get env-map "MONO_FLASH_PROVIDER")
        thinking-model   (get env-map "MONO_THINKING_MODEL")
        thinking-provider (get env-map "MONO_THINKING_PROVIDER")]
    {:flash    (when flash-model
                 (let [spec (parse-model-spec flash-model)]
                   {:id       (:id spec)
                    :provider (or (:provider spec) flash-provider default-provider)}))
     :default  (when default-model
                 (let [spec (parse-model-spec default-model)]
                   {:id       (:id spec)
                    :provider (or (:provider spec) default-provider)}))
     :thinking (when thinking-model
                 (let [spec (parse-model-spec thinking-model)]
                   {:id       (:id spec)
                    :provider (or (:provider spec) thinking-provider default-provider)}))}))

(defn load-tier-config
  "Build tier config map from environment variables and settings.
   Returns {:flash {...} :default {...} :thinking {...}}.
   Each value is {:id model-id :provider provider-id} or nil."
  [settings]
  (build-tier-config {"MONO_DEFAULT_MODEL"    (System/getenv "MONO_DEFAULT_MODEL")
                      "MONO_DEFAULT_PROVIDER" (System/getenv "MONO_DEFAULT_PROVIDER")
                      "MONO_FLASH_MODEL"      (System/getenv "MONO_FLASH_MODEL")
                      "MONO_FLASH_PROVIDER"   (System/getenv "MONO_FLASH_PROVIDER")
                      "MONO_THINKING_MODEL"   (System/getenv "MONO_THINKING_MODEL")
                      "MONO_THINKING_PROVIDER" (System/getenv "MONO_THINKING_PROVIDER")}
                     settings))

(defn resolve-model
  "Resolve the concrete model for a given tier.
   If the requested tier has explicit config, use it.
   Otherwise fall back to the session's current model (fallback-model).
   The :default tier config is NOT used as a universal fallback —
   it only applies when tier is :default."
  [tier-config tier fallback-model]
  (or (get tier-config tier)
      fallback-model))

;; ---------------------------------------------------------------------------
;; Complexity estimation (heuristic, score-based)
;; ---------------------------------------------------------------------------

(def ^:private complexity-keywords
  #{"架构" "重构" "设计" "分析" "refactor" "redesign" "architect" "analyze"
    "review" "审查" "优化" "migrate" "迁移" "performance" "性能"})

(def ^:private simple-patterns
  [#"(?i)^(what|how|why|when|where|who)\s"
   #"^(什么|怎么|如何|为什么|哪里|谁)"
   #"(?i)^(explain|tell me|show me|list)\s"
   #"^(解释|告诉|给我|列出)"])

(defn estimate-complexity
  "Heuristic complexity estimation. Returns :flash, :default, or :thinking.
   Based on message length, keywords, conversation depth, and patterns."
  [user-message messages]
  (let [text     (str user-message)
        len      (count text)
        msg-count (count messages)
        lower    (str/lower-case text)

        ;; Score components
        len-score  (cond (< len 150) -2 (> len 800) 2 :else 0)
        kw-score   (if (some #(str/includes? lower %) complexity-keywords) 2 0)
        depth-score (if (> msg-count 20) 1 0)
        pattern-score (if (some #(re-find % text) simple-patterns) -1 0)

        total-score (+ len-score kw-score depth-score pattern-score)]

    (log/debug "Complexity score:" total-score "for message length:" len)
    (cond
      (<= total-score -1) :flash
      (>= total-score 3)  :thinking
      :else               :default)))

;; ---------------------------------------------------------------------------
;; Tier selection
;; ---------------------------------------------------------------------------

(defn select-tier
  "Select the model tier for a session + user message.
   If session has :tier-override, use that. Otherwise auto-estimate."
  [session user-message]
  (or (:tier-override session)
      (estimate-complexity user-message (:messages session))))

(defn tier-label
  "Human-readable label for a tier."
  [tier]
  (case tier
    :flash    "Flash"
    :default  "Default"
    :thinking "Thinking"
    (str tier)))
