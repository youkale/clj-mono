(ns mono.agent.storage-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.storage :as storage]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(defn- create-temp-dir []
  (let [path (str (System/getProperty "java.io.tmpdir") "/mono-test-" (java.util.UUID/randomUUID))]
    (.mkdirs (io/file path))
    path))

(defn- delete-dir [path]
  (let [dir (io/file path)]
    (when (.exists dir)
      (doseq [f (reverse (file-seq dir))]
        (.delete f)))))

(deftest storage-test
  (let [test-dir (create-temp-dir)]
    (try
      (with-redefs [storage/config-dir test-dir]
        (testing "ensure-config-dir!"
          (storage/ensure-config-dir!)
          (is (.exists (io/file test-dir))))

        (testing "save and load edn"
          (let [data {:foo "bar" :baz 123}
                filename "test.edn"]
            (storage/save-edn! filename data)
            (is (= data (storage/load-edn filename)))))

        (testing "api keys"
          (let [keys {:anthropic "sk-123"}]
            (storage/save-api-keys! keys)
            (is (= keys (storage/load-api-keys)))))

        (testing "settings"
          (let [settings {:theme "dark"}]
            (storage/save-settings! settings)
            (is (= settings (storage/load-settings)))))

        (testing "sessions"
          (let [session {:history []}
                id "session-1"]
            (storage/save-session! id session)
            (is (= session (storage/load-session id)))
            (let [sessions (storage/list-sessions)]
              (is (= 1 (count sessions)))
              (is (= id (:id (first sessions))))))))
      (finally
        (delete-dir test-dir)))))
