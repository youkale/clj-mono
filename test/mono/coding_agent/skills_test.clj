(ns mono.coding-agent.skills-test
  "已迁移至 mono.agent.skills-test，此处保留测试转发兼容。"
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.skills :as skills]
            [clojure.java.io :as io]))

(deftest front-matter-test
  (testing "Extract front matter"
    (let [content "---\nname: test\ndescription: desc\n---\nBody content"
          result  (#'skills/extract-front-matter content)]
      (is (= "name: test\ndescription: desc" (:header result)))
      (is (= "Body content" (:body result)))))

  (testing "No front matter"
    (let [content "Just body"
          result  (#'skills/extract-front-matter content)]
      (is (nil? (:header result)))
      (is (= "Just body" (:body result))))))

(deftest parse-header-test
  (testing "Parsing header lines"
    (let [header "name: test-skill\ndescription: A cool skill\ndisable-model-invocation: true"
          result (#'skills/parse-header header)]
      (is (= "test-skill" (get result "name")))
      (is (= "A cool skill" (get result "description")))
      (is (= "true" (get result "disable-model-invocation"))))))

(deftest parse-skill-file-test
  (let [temp-file (java.io.File/createTempFile "test-skill" ".md")]
    (spit temp-file "---\nname: my-skill\n---\nHello Skill")
    (try
      (testing "Parsing a valid skill file"
        (let [skill (skills/parse-skill-file temp-file)]
          (is (= "my-skill" (:name skill)))
          (is (= "Hello Skill" (:content skill)))))
      (finally
        (.delete temp-file)))))
