(ns mono.agent.tools.edit-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.edit :as edit]
            [clojure.java.io :as io]))

(deftest edit-execute-test
  (let [temp-file (str (System/getProperty "java.io.tmpdir") "/edit-test-" (java.util.UUID/randomUUID) ".txt")]
    (spit temp-file "line1\nline2\nline3")
    (try
      (testing "Simple string replacement"
        (let [result (edit/execute "e1" {:path temp-file :old-string "line2" :new-string "replaced-line"})]
          (is (not (:is-error result)))
          (is (= "line1\nreplaced-line\nline3" (clojure.string/trim (slurp temp-file))))))

      (testing "Error when old-string is not found"
        (let [result (edit/execute "e2" {:path temp-file :old-string "non-existent" :new-string "foo"})]
          (is (:is-error result))
          (is (clojure.string/includes? (:text (first (:content result))) "could not find old-string"))))

      (testing "Error when old-string is not unique"
        (spit temp-file "duplicate\nduplicate")
        (let [result (edit/execute "e3" {:path temp-file :old-string "duplicate" :new-string "unique"})]
          (is (:is-error result))
          (is (clojure.string/includes? (:text (first (:content result))) "not unique"))))

      (finally
        (.delete (io/file temp-file))))))
