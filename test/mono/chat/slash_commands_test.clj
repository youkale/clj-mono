(ns mono.chat.slash-commands-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [mono.agent.tasks :as tasks]
            [mono.chat.slash-commands :as sc]))

(deftest handle-command-test
  (let [session {:model-id "anthropic/claude-3" :provider-id "anthropic" :messages []}]
    (testing "Default command"
      (is (= {:input "hello"} (sc/handle-command session "hello"))))

    (testing "/clear command"
      (is (= :clear (:action (sc/handle-command session "/clear")))))

    (testing "/status command"
      (with-redefs [tasks/get-tasks (constantly [])]
        (let [result (sc/handle-command session "/status")]
          (is (nil? (:input result))))))

    (testing "/model command"
      (testing "Show current model"
        (is (nil? (:action (sc/handle-command session "/model")))))
      (testing "Change model"
        (let [result (sc/handle-command session "/model openai/gpt-4o")]
          (is (= :model (:action result)))
          (is (= "openai/gpt-4o" (:model-id result))))))

    (testing "/plan command"
      (is (str/includes? (:input (sc/handle-command session "/plan fix bugs")) "plan' tool")))))

(deftest handle-skill-command-test
  (let [skills {"test" {:name "test" :description "desc" :content "content"}}]
    (testing "Skill expansion"
      (let [result (#'sc/handle-skill-command skills "/skill:test msg")]
        (is (str/includes? result "<skill name=\"test\">"))
        (is (str/includes? result "<args>\nmsg\n</args>"))))

    (testing "Unknown skill"
      (is (= "/skill:unknown" (#'sc/handle-skill-command skills "/skill:unknown"))))))

(deftest process-user-input-test
  (let [session {:skills {} :model-id "m1" :provider-id "p1"}]
    (testing "Plain text input"
      (is (= {:input "hello"} (sc/process-user-input session "hello"))))

    (testing "Shell command (!)"
      (is (= {:action :shell :input "ls"} (sc/process-user-input session "!ls"))))

    (testing "Slash command (/clear)"
      (is (= :clear (:action (sc/process-user-input session "/clear")))))))

(deftest process-user-input-file-reference-test
  (let [session   {:skills {} :model-id "m1" :provider-id "p1"}
        temp-file (java.io.File/createTempFile "sc-ref" ".txt")
        temp-path (.getAbsolutePath temp-file)]
    (spit temp-file "hello from file")
    (try
      (testing "inline @path file content"
        (let [result (sc/process-user-input session (str "Please read @" temp-path))
              input  (:input result)]
          (is (str/includes? input "<file path=\""))
          (is (str/includes? input "hello from file"))
          (is (str/includes? input "</file>"))))

      (testing "missing file keeps original token"
        (let [missing (str temp-path ".missing")
              result  (sc/process-user-input session (str "check @" missing))]
          (is (str/includes? (:input result) (str "@" missing)))))
      (finally
        (.delete (io/file temp-path))))))
