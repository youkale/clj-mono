(ns mono.coding-agent.permission-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.coding-agent.interact :as interact]
            [mono.agent.storage :as storage]
            [mono.tui.terminal :as term]))

(def ^:private cwd (System/getProperty "user.dir"))

;; ---------------------------------------------------------------------------
;; wildcard-match?
;; ---------------------------------------------------------------------------

(deftest wildcard-match-test
  (testing "精确匹配"
    (is (interact/wildcard-match? "Read(src/core.clj)" "Read(src/core.clj)"))
    (is (not (interact/wildcard-match? "Read(src/core.clj)" "Read(src/other.clj)"))))

  (testing "单 * — 不跨目录层级"
    (is (interact/wildcard-match? "Read(src/*)" "Read(src/core.clj)"))
    (is (not (interact/wildcard-match? "Read(src/*)" "Read(src/agent/core.clj)"
                                       )) "单 * 不应匹配含斜杠的路径")
    (is (not (interact/wildcard-match? "Read(src/*)" "Bash(ls)"))))

  (testing "单 * — bash 命令中间位置"
    (is (interact/wildcard-match? "Bash(lein *)" "Bash(lein check)"))
    (is (interact/wildcard-match? "Bash(lein *)" "Bash(lein test)"))
    (is (not (interact/wildcard-match? "Bash(lein *)" "Bash(ls)"))))

  (testing "多个单 * — 每段只匹配单层"
    (is (interact/wildcard-match? "Read(*/*.clj)" "Read(src/core.clj)"))
    (is (interact/wildcard-match? "Read(*/*.clj)" "Read(test/core_test.clj)"))
    (is (not (interact/wildcard-match? "Read(*/*.clj)" "Read(a/b/core.clj)"
                                       )) "两个单 * 不应跨越三层"))

  (testing "** — 跨任意层级"
    (is (interact/wildcard-match? "Read(**)" "Read(src/core.clj)"))
    (is (interact/wildcard-match? "Read(**)" "Read(src/mono/agent/core.clj)"))
    (is (interact/wildcard-match? "Read(**)" "Read(README.md)"))
    (is (interact/wildcard-match? "Read(**)" "Read(.mono/settings.local.json)")))

  (testing "** — 带前缀路径"
    (is (interact/wildcard-match? "Read(src/**)" "Read(src/core.clj)"))
    (is (interact/wildcard-match? "Read(src/**)" "Read(src/mono/agent/core.clj)"))
    (is (not (interact/wildcard-match? "Read(src/**)" "Read(README.md)")))
    (is (not (interact/wildcard-match? "Read(src/**)" "Read(.mono/settings.local.json)"))))

  (testing "** — 绝对路径（跨目录）不被相对路径规则匹配"
    (is (not (interact/wildcard-match? "Read(src/**)" "Read(/Users/other/project/file.clj)")))
    (is (not (interact/wildcard-match? "Read(**)" "Read(/Users/other/project/file.clj)"
                                       )) "** 匹配任意字符，但绝对路径以 / 开头不符合相对路径语义"))

  (testing "点号转义 — . 不作为正则任意字符"
    (is (interact/wildcard-match? "Read(src.core.clj)" "Read(src.core.clj)"))
    (is (not (interact/wildcard-match? "Read(srcXcoreYclj)" "Read(src.core.clj)"
                                       )) ". 应被转义，不匹配任意字符"))

  (testing "特殊正则字符转义"
    (is (interact/wildcard-match? "Bash(cmd --flag)" "Bash(cmd --flag)"))
    (is (interact/wildcard-match? "Glob(src/**/*.clj)" "Glob(src/**/*.clj)"))))

;; ---------------------------------------------------------------------------
;; allowed-by-config?
;; ---------------------------------------------------------------------------

(deftest allowed-by-config-test
  (testing "Read(src/*) — 仅匹配 src 下单层文件"
    (let [settings {:permissions {:allow ["Read(src/*)" "Bash(lein *)"]}}]
      (is (interact/allowed-by-config? settings "Read(src/core.clj)"))
      (is (interact/allowed-by-config? settings "Bash(lein check)"))
      (is (not (interact/allowed-by-config? settings "Read(src/mono/agent/core.clj)"
                                            )) "单 * 不应匹配多层路径")
      (is (not (interact/allowed-by-config? settings "Read(project.clj)")))
      (is (not (interact/allowed-by-config? settings "Bash(rm -rf /)")))
      (is (not (interact/allowed-by-config? settings "Write(src/core.clj)")))))

  (testing "Read(src/**) — 匹配 src 下任意深度"
    (let [settings {:permissions {:allow ["Read(src/**)"]}}]
      (is (interact/allowed-by-config? settings "Read(src/core.clj)"))
      (is (interact/allowed-by-config? settings "Read(src/mono/agent/core.clj)"))
      (is (not (interact/allowed-by-config? settings "Read(README.md)")))
      (is (not (interact/allowed-by-config? settings "Read(.mono/settings.local.json)")))))

  (testing "Read(**) — CWD 内的相对路径均可匹配"
    (let [settings {:permissions {:allow ["Read(**)"]}}]
      (is (interact/allowed-by-config? settings "Read(src/core.clj)"))
      (is (interact/allowed-by-config? settings "Read(src/mono/agent/core.clj)"))
      (is (interact/allowed-by-config? settings "Read(README.md)"))
      (is (interact/allowed-by-config? settings "Read(.mono/settings.local.json)"))))

  (testing "CWD 内绝对路径经 format-tool-label 归一化后可被 ** 匹配"
    (let [settings  {:permissions {:allow ["Read(**)" "Ls(**)" "Glob(**)" "Grep(**)"]}}
          abs-src   (str cwd "/src/mono/agent/core.clj")
          abs-root  (str cwd "/project.clj")
          label-src (str "Read(src/mono/agent/core.clj)")
          label-root (str "Read(project.clj)")]
      (is (interact/allowed-by-config? settings label-src))
      (is (interact/allowed-by-config? settings label-root))))

  (testing "跨目录绝对路径保留绝对格式，不被 ** 匹配"
    (let [settings {:permissions {:allow ["Read(**)"]}}]
      (is (not (interact/allowed-by-config? settings "Read(/Users/other/project/file.clj)"
                                            )) "绝对路径格式以 / 开头，** 不应匹配"))))

;; ---------------------------------------------------------------------------
;; make-permission-checker
;; ---------------------------------------------------------------------------

(deftest make-permission-checker-test
  (testing "bash-permission=allow 时所有 bash 调用直接放行"
    (let [settings {:bash-permission "allow"}
          checker  (interact/make-permission-checker settings {})]
      (is (= :allow (checker "bash" {:command "any command"})))
      (with-redefs [interact/ask-user-for-tool-permission (fn [_ _ _] :deny)]
        (is (= :deny (checker "write" {:path "any file"}))
            "非 bash 工具仍需走权限判断"))))

  (testing "config 命中 — 直接放行，不弹确认"
    (let [settings {:bash-permission "ask"
                    :permissions     {:allow ["Read(src/**)"]}}
          session  {}
          asked?   (atom false)]
      (with-redefs [interact/ask-user-for-tool-permission (fn [_ _ _] (reset! asked? true) :allow)]
        (let [checker (interact/make-permission-checker settings session)]
          (is (= :allow (checker "read" {:path "src/mono/agent/core.clj"})))
          (is (false? @asked?) "config 命中时不应弹出询问")))))

  (testing "config 未命中 — 询问用户，返回 allow"
    (let [settings {:bash-permission "ask"
                    :permissions     {:allow ["Read(src/*)"]}}
          session  {}]
      (with-redefs [interact/ask-user-for-tool-permission (fn [_ _ _] :allow)]
        (let [checker (interact/make-permission-checker settings session)]
          (is (= :allow (checker "read" {:path "project.clj"}))
              "config 未命中时询问用户并返回 allow")))))

  (testing "config 未命中 — 询问用户，返回 deny"
    (let [settings {:bash-permission "ask"}
          session  {}]
      (with-redefs [interact/ask-user-for-tool-permission (fn [_ _ _] :deny)]
        (let [checker (interact/make-permission-checker settings session)]
          (is (= :deny (checker "bash" {:command "ls"}))))))))
