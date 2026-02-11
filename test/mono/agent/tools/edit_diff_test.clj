(ns mono.agent.tools.edit-diff-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.edit-diff :as edit-diff]
            [clojure.java.io :as io]))

(deftest edit-diff-execute-test
  (let [temp-file (str (System/getProperty "java.io.tmpdir") "/edit-diff-test-" (java.util.UUID/randomUUID) ".txt")]
    (spit temp-file "start\nmiddleware\nend")
    (try
      (testing "Apply single SEARCH/REPLACE block"
        (let [diff "<<<<<<< SEARCH\nmiddleware\n=======\nNEW CONTENT\n>>>>>>> REPLACE"
              result (edit-diff/execute "ed1" {:path temp-file :diff diff} {})]
          (is (not (:is-error result)))
          (is (= "start\nNEW CONTENT\nend" (clojure.string/trim (slurp temp-file))))))

      (testing "Apply multiple blocks"
        (spit temp-file "line1\nline2\nline3\nline4")
        (let [diff (str "<<<<<<< SEARCH\nline1\n=======\nLINE-ONE\n>>>>>>> REPLACE\n"
                        "<<<<<<< SEARCH\nline4\n=======\nLINE-FOUR\n>>>>>>> REPLACE")
              result (edit-diff/execute "ed2" {:path temp-file :diff diff} {})]
          (is (not (:is-error result)))
          (is (= "LINE-ONE\nline2\nline3\nLINE-FOUR" (clojure.string/trim (slurp temp-file))))))

      (testing "Error when SEARCH block not found"
        (let [diff "<<<<<<< SEARCH\nmissing-line\n=======\nREPLACE\n>>>>>>> REPLACE"
              result (edit-diff/execute "ed3" {:path temp-file :diff diff} {})]
          (is (:is-error result))
          (is (clojure.string/includes? (:text (first (:content result))) "Search block not found"))))

      (finally
        (.delete (io/file temp-file))))))
