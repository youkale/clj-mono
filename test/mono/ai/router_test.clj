(ns mono.ai.router-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.ai.router :as router]))

(deftest parse-model-spec-test
  (testing "Parsing valid specs"
    (is (= {:id "gpt-4" :provider "openai"} (router/parse-model-spec "openai/gpt-4")))
    (is (= {:id "claude-3" :provider "anthropic"} (router/parse-model-spec "anthropic/claude-3"))))
  (testing "Parsing partial specs"
    (is (= {:id "gpt-4" :provider nil} (router/parse-model-spec "gpt-4"))))
  (testing "Invalid specs"
    (is (nil? (router/parse-model-spec "")))
    (is (nil? (router/parse-model-spec nil)))))

(deftest complexity-estimation-test
  (testing "Low complexity detection"
    (is (= :flash (router/estimate-complexity "hi" [])))
    (is (= :flash (router/estimate-complexity "什么是 Clojure？" []))))

  (testing "High complexity detection"
    (let [long-msg (apply str (repeat 900 "a"))]
      (is (= :thinking (router/estimate-complexity (str long-msg " 请重构这段代码并进行性能分析") []))))

    (testing "Deep conversation depth"
      (let [msgs (vec (repeat 21 {:role :user :content "o"}))
            medium-text (apply str (repeat 200 "a"))]
        (is (= :default (router/estimate-complexity medium-text msgs)))))))

(def ^:private no-env {})

(deftest load-tier-config-test
  (testing "All tiers nil when env-map and settings are empty"
    (let [config (router/build-tier-config no-env {})]
      (is (nil? (:flash config)))
      (is (nil? (:default config)))
      (is (nil? (:thinking config)))))

  (testing "Default tier built from settings map"
    (let [config (router/build-tier-config no-env {:default-model    "gpt-4"
                                                   :default-provider "openai"})]
      (is (= {:id "gpt-4" :provider "openai"} (:default config)))))

  (testing "Env var takes precedence over settings for default model"
    (let [config (router/build-tier-config {"MONO_DEFAULT_MODEL"    "env-model"
                                            "MONO_DEFAULT_PROVIDER" "env-provider"}
                                           {:default-model    "settings-model"
                                            :default-provider "settings-provider"})]
      (is (= {:id "env-model" :provider "env-provider"} (:default config)))))

  (testing "Provider embedded in model spec overrides separate provider setting"
    (let [config (router/build-tier-config no-env {:default-model    "anthropic/claude-3"
                                                   :default-provider "openai"})]
      (is (= {:id "claude-3" :provider "anthropic"} (:default config)))))

  (testing "Default tier nil when model not configured"
    (let [config (router/build-tier-config no-env {:default-provider "openai"})]
      (is (nil? (:default config)))))

  (testing "Flash tier built from env-map; falls back to default-provider"
    (let [config (router/build-tier-config {"MONO_FLASH_MODEL"   "gemini-flash"
                                            "MONO_DEFAULT_MODEL" "gpt-4"
                                            "MONO_DEFAULT_PROVIDER" "openai"}
                                           {})]
      (is (= {:id "gemini-flash" :provider "openai"} (:flash config)))))

  (testing "Flash tier provider overrides default-provider"
    (let [config (router/build-tier-config {"MONO_FLASH_MODEL"      "gemini-flash"
                                            "MONO_FLASH_PROVIDER"   "google"
                                            "MONO_DEFAULT_PROVIDER" "openai"}
                                           {})]
      (is (= {:id "gemini-flash" :provider "google"} (:flash config)))))

  (testing "Thinking tier built from env-map"
    (let [config (router/build-tier-config {"MONO_THINKING_MODEL"    "o3"
                                            "MONO_THINKING_PROVIDER" "openai"}
                                           {})]
      (is (= {:id "o3" :provider "openai"} (:thinking config))))))

(deftest resolve-model-test
  (let [tier-config {:flash   {:id "gemini-flash" :provider "google"}
                     :default {:id "claude-3"     :provider "anthropic"}}]

    (testing "Returns model for configured tier"
      (is (= {:id "gemini-flash" :provider "google"}
             (router/resolve-model tier-config :flash "fallback"))))

    (testing "Falls back to fallback-model when tier not configured"
      (is (= "session-model"
             (router/resolve-model tier-config :thinking "session-model"))))

    (testing "Returns nil when tier not configured and fallback is nil"
      (is (nil? (router/resolve-model tier-config :thinking nil))))

    (testing ":default config not used as fallback for other tiers"
      ;; :thinking 未配置时应使用 fallback，而不是 :default tier 的值
      (is (= "session-model"
             (router/resolve-model tier-config :thinking "session-model")))
      (is (not= {:id "claude-3" :provider "anthropic"}
                (router/resolve-model tier-config :thinking "session-model"))))))

(deftest tier-selection-test
  (testing "Locking tier"
    (let [session {:tier-override :thinking}]
      (is (= :thinking (router/select-tier session "hi")))))
  (testing "Auto selection"
    (let [session {:messages []}]
      (is (= :flash (router/select-tier session "hi"))))))
