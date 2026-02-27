(ns mono.agent.tools.utils-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.string :as str]
            [mono.agent.tools.utils :as utils]))

(def ^:private cwd (System/getProperty "user.dir"))

(deftest tool-definition->llm-test
  (testing "Conversion with schema"
    (let [tool {:name "test-tool"
                :description "A test tool"
                :input-schema {:type "object"
                               :properties {:path {:type "string"}}
                               :required ["path"]}}
          llm-tool (utils/tool-definition->llm tool)]
      (is (= "test-tool" (:name llm-tool)))
      (is (= "A test tool" (:description llm-tool)))
      (is (= {:type "object"
              :properties {:path {:type "string"}}
              :required ["path"]}
             (:input_schema llm-tool)))))

  (testing "Conversion with default schema"
    (let [tool {:name "no-schema"}
          llm-tool (utils/tool-definition->llm tool)]
      (is (= {:type "object"
              :properties {}
              :required []}
             (:input_schema llm-tool))))))

(deftest format-tool-label-test
  (testing "bash — 直接使用 command 字符串，不做路径归一化"
    (is (= "Bash(ls -la)" (utils/format-tool-label "bash" {:command "ls -la"})))
    (is (= "Bash" (utils/format-tool-label "bash" {}))))

  (testing "glob / grep — 使用 pattern，不做路径归一化"
    (is (= "Glob(src/**/*.clj)" (utils/format-tool-label "glob" {:pattern "src/**/*.clj"})))
    (is (= "Glob" (utils/format-tool-label "glob" {})))
    (is (= "Grep(defn)" (utils/format-tool-label "grep" {:pattern "defn"})))
    (is (= "Grep" (utils/format-tool-label "grep" {}))))

  (testing "plan / question / todo / follow-up — 常量标签"
    (is (= "Plan" (utils/format-tool-label "plan" {})))
    (is (= "Question" (utils/format-tool-label "question" {})))
    (is (= "Todo" (utils/format-tool-label "todo" {})))
    (is (= "Follow-up" (utils/format-tool-label "follow-up" {}))))

  (testing "webfetch — 使用 url 参数"
    (is (= "Webfetch(https://example.com)"
           (utils/format-tool-label "webfetch" {:url "https://example.com"})))
    (is (= "Webfetch" (utils/format-tool-label "webfetch" {}))))

  (testing "未知工具 — 首字母大写"
    (is (= "Custom" (utils/format-tool-label "custom" {}))))

  (testing "read — 相对路径保持不变"
    (is (= "Read(src/mono/agent/core.clj)"
           (utils/format-tool-label "read" {:path "src/mono/agent/core.clj"})))
    (is (= "Read" (utils/format-tool-label "read" {}))))

  (testing "read — CWD 内的绝对路径归一化为相对路径"
    (let [abs-path (str cwd "/src/mono/agent/core.clj")
          label    (utils/format-tool-label "read" {:path abs-path})]
      (is (= "Read(src/mono/agent/core.clj)" label))
      (is (not (str/starts-with? label "Read(/")))))

  (testing "read — 跨越 CWD 的绝对路径保留绝对路径（无法被 ** 通配）"
    (let [abs-path "/Users/other-project/src/main.clj"
          label    (utils/format-tool-label "read" {:path abs-path})]
      (is (= (str "Read(" abs-path ")") label))
      (is (str/starts-with? label "Read(/"))))

  (testing "write — 路径归一化行为与 read 一致"
    (is (= "Write(src/output.txt)"
           (utils/format-tool-label "write" {:path "src/output.txt"})))
    (let [abs-path (str cwd "/project.clj")]
      (is (= "Write(project.clj)"
             (utils/format-tool-label "write" {:path abs-path})))))

  (testing "edit — 路径归一化行为与 read 一致"
    (is (= "Edit(src/foo.clj)"
           (utils/format-tool-label "edit" {:path "src/foo.clj"}))))

  (testing "ls — 路径归一化行为与 read 一致"
    (is (= "Ls(src)" (utils/format-tool-label "ls" {:path "src"})))
    (let [abs-path (str cwd "/src")]
      (is (= "Ls(src)" (utils/format-tool-label "ls" {:path abs-path})))))

  (testing "find — 路径归一化行为与 read 一致"
    (is (= "Find(.)" (utils/format-tool-label "find" {:path "."}))))

  (testing "edit_diff — 路径归一化行为与 read 一致"
    (is (= "Edit-diff(src/core.clj)"
           (utils/format-tool-label "edit_diff" {:path "src/core.clj"})))))
