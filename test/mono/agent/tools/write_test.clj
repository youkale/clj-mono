(ns mono.agent.tools.write-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.write :as write]
            [clojure.java.io :as io]))

(deftest write-execute-test
  (let [temp-dir (str (System/getProperty "java.io.tmpdir") "/write-test-" (java.util.UUID/randomUUID))
        temp-file (str temp-dir "/subdir/test.txt")]
    (try
      (testing "Write to a new file in a new directory"
        (let [result (write/execute "w1" {:path temp-file :content "hello world"})]
          (is (not (:is-error result)))
          (is (.exists (io/file temp-file)))
          (is (= "hello world" (slurp temp-file)))))

      (testing "Overwrite existing file"
        (write/execute "w2" {:path temp-file :content "new content"})
        (is (= "new content" (slurp temp-file))))

      (finally
        (let [df (fn recursive-delete [f]
                   (when (.isDirectory f)
                     (doseq [child (.listFiles f)]
                       (recursive-delete child)))
                   (.delete f))]
          (df (io/file temp-dir)))))))
