(ns mono.ai.api-registry-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.ai.api-registry :as registry]
            [mono.ai.providers.anthropic :as anthropic]
            [mono.ai.providers.openai :as openai]
            [mono.ai.providers.google :as google]))

(deftest get-provider-test
  (testing "Anthropic provider creation"
    (with-redefs [anthropic/make-provider (fn [key url] {:type :anthropic :key key})]
      (let [p (registry/get-provider {:api-kind :anthropic-messages :api-key "sk-1"})]
        (is (= :anthropic (:type p)))
        (is (= "sk-1" (:key p))))))

  (testing "OpenAI provider creation"
    (with-redefs [openai/make-provider (fn [key url] {:type :openai :key key})]
      (let [p (registry/get-provider {:api-kind :openai-chat :api-key "sk-2"})]
        (is (= :openai (:type p)))
        (is (= "sk-2" (:key p))))))

  (testing "Google provider creation"
    (with-redefs [google/make-provider (fn [key url] {:type :google :key key})]
      (let [p (registry/get-provider {:api-kind :gemini-chat :api-key "sk-3"})]
        (is (= :google (:type p)))
        (is (= "sk-3" (:key p)))))))
