(ns mono.chat.interact-test
  (:require [cheshire.core :as json]
            [clojure.test :refer [deftest is testing]]
            [mono.chat.interact :as interact]
            [mono.chat.ui-utils :as ui-utils]
            [mono.tui.terminal :as term]))

(deftest parse-selection-input-test
  (testing "single select defaults to first option"
    (is (= {:indexes [1]}
           (#'interact/parse-selection-input "" 3 false))))

  (testing "multiple select supports comma and spaces"
    (is (= {:indexes [1 3]}
           (#'interact/parse-selection-input "1, 3" 3 true))))

  (testing "single select rejects multiple indexes"
    (is (= "Please choose exactly one option."
           (:error (#'interact/parse-selection-input "1 2" 3 false)))))

  (testing "invalid index range returns error"
    (is (= "Option index must be between 1 and 4."
           (:error (#'interact/parse-selection-input "5" 3 true))))))

(deftest handle-question-tool-test
  (testing "collects selected labels and custom answer"
    (let [inputs (atom ["2" "1,3" "my custom answer"]) 
          args {:questions [{:header "Runtime"
                             :question "How to proceed?"
                             :options [{:label "Safe" :description "Run safe path"}
                                       {:label "Fast" :description "Run faster path"}]}
                            {:header "Checks"
                             :question "What checks to run?"
                             :multiple true
                             :options [{:label "Unit" :description "Run unit tests"}
                                       {:label "Lint" :description "Run linter"}]}]}]
      (with-redefs [interact/read-user-input (fn [_ _ _]
                                               (let [next-input (first @inputs)]
                                                 (swap! inputs subvec 1)
                                                 next-input))
                    term/line-reader (atom :fake-reader)
                    ui-utils/print-separator (fn [& _] nil)]
        (let [result (interact/handle-question-tool! args {})
              payload (json/parse-string (get-in result [:result :content 0 :text]) true)]
          (is (:intercepted? result))
          (is (false? (get-in result [:result :is-error])))
          (is (= ["Fast"] (get-in payload [:answers 0 :answers])))
          (is (= ["Unit" "my custom answer"] (get-in payload [:answers 1 :answers]))))))))
