(ns mono.agent.tools.read-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.read :as read]
            [clojure.java.io :as io]))

(deftest read-execute-test
  (let [temp-file (java.io.File/createTempFile "read-test" ".txt")]
    (spit temp-file "line 1\nline 2\nline 3\nline 4\nline 5")
    (try
      (testing "Read entire file"
        (let [result (read/execute "r1" {:path (.getAbsolutePath temp-file)})]
          (is (not (:is-error result)))
          (is (= "line 1\nline 2\nline 3\nline 4\nline 5" (:text (first (:content result)))))))

      (testing "Read with offset and limit"
        (let [result (read/execute "r1" {:path (.getAbsolutePath temp-file)
                                       :offset 2
                                       :limit 2})]
          (is (not (:is-error result)))
          (is (= "line 2\nline 3" (:text (first (:content result)))))))

      (testing "Read non-existent file"
        (let [result (read/execute "r1" {:path "/non/existent/file"})]
          (is (:is-error result))
          (is (clojure.string/includes? (:text (first (:content result))) "Error"))))
      (finally
        (.delete temp-file)))))
