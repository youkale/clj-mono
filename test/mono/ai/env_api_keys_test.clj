(ns mono.ai.env-api-keys-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.ai.env-api-keys :as api-keys]))

(deftest get-env-config-normalization-test
  (testing "Config retrieval with keyword"
    (let [config (api-keys/get-env-config :openrouter)]
      (is (= :openai-chat (:api-kind config)))))

  (testing "Config retrieval with string"
    (let [config (api-keys/get-env-config "openrouter")]
      (is (= :openai-chat (:api-kind config))))))
