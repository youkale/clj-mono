(ns mono.claw.handler-test
  (:require [cheshire.core :as json]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [mono.claw.backend :as backend]
            [mono.claw.backends.webhook :as wb]
            [mono.claw.handler :as handler]
            [mono.claw.state :as state]))

;; --- 测试辅助 ---

(defn- fixture [f]
  (reset! state/settings {:model-id "test-model" :provider-id "anthropic"})
  (f)
  (reset! state/settings {}))

(use-fixtures :each fixture)

(defn- make-webhook-req
  "构造 webhook POST 请求。"
  [body & {:keys [secret] :or {secret nil}}]
  (let [headers (cond-> {"Content-Type" "application/json"}
                  secret (assoc "x-claw-secret" secret))]
    {:request-method :post
     :uri            "/webhook"
     :headers        headers
     :body           (json/generate-string body)}))

;; --- 健康检查测试 ---

(deftest health-check-test
  (let [app (handler/make-app (wb/make-webhook-backend {}))
        res (app {:request-method :get :uri "/health" :headers {}})]
    (is (= 200 (:status res)))
    (let [body (json/parse-string (:body res) true)]
      (is (= "ok" (:status body)))
      (is (= "claw" (:service body))))))

;; --- 鉴权失败测试 ---

(deftest webhook-auth-fail-test
  (let [backend (wb/make-webhook-backend {:secret "correct-secret"})
        app    (handler/make-app backend)
        req    (make-webhook-req {:sender_id "alice" :text "hello"} :secret "wrong")]
    (is (= 401 (:status (app req))))))

;; --- 无效 payload 测试 ---

(deftest webhook-bad-payload-test
  (let [app (handler/make-app (wb/make-webhook-backend {}))
        req {:request-method :post
             :uri "/webhook"
             :headers {}
             :body "not-json"}]
    (is (= 400 (:status (app req))))))

(deftest webhook-missing-sender-test
  (let [app (handler/make-app (wb/make-webhook-backend {}))
        req (make-webhook-req {:text "hello"})]  ;; 缺 sender_id
    (is (= 400 (:status (app req))))))

;; --- 404 测试 ---

(deftest not-found-test
  (let [app (handler/make-app (wb/make-webhook-backend {}))
        res (app {:request-method :get :uri "/unknown" :headers {}})]
    (is (= 404 (:status res)))))

;; --- 正常处理测试（Mock agent） ---

(deftest webhook-success-test
  (let [app (handler/make-app (wb/make-webhook-backend {}))
        req (make-webhook-req {:sender_id "alice" :text "hello" :message_id "m1"})]
    ;; 拦截 ca/run-im-turn 避免实际调用 AI API
    (with-redefs [mono.claw.agent/run-im-turn
                  (fn [_session _im-msg]
                    {:text         "你好！"
                     :new-messages [{:role :user    :content [{:type :text :text "hello"}]}
                                    {:role :assistant :content [{:type :text :text "你好！"}]}]
                     :usage        {:input 10 :output 5}
                     :error?       false})]
      (let [res  (app req)
            body (json/parse-string (:body res) true)]
        (is (= 200 (:status res)))
        (is (= "你好！" (:reply body)))
        (is (false? (:error? body)))))))
