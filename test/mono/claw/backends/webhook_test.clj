(ns mono.claw.backends.webhook-test
  (:require [clojure.test :refer [deftest is testing]]
            [mono.claw.backend :as backend]
            [mono.claw.backends.webhook :as wb]))

(deftest parse-text-message-test
  (let [b (wb/make-webhook-backend {})]

    (testing "默认（无 type 字段）解析为文本消息"
      (let [req {:body (str "{\"sender_id\":\"alice\","
                            "\"text\":\" 你好 \","
                            "\"channel_id\":\"g1\","
                            "\"message_id\":\"m1\"}")}
            msg (backend/parse-incoming b req)]
        (is (some? msg))
        (is (= :text (:message-type msg)))
        (is (= "alice" (:sender-id msg)))
        (is (= "你好" (:text msg)))
        (is (= "g1" (:channel-id msg)))
        (is (= "m1" (:message-id msg)))
        (is (= :webhook (:platform msg)))))

    (testing "显式 type=text"
      (let [req {:body "{\"sender_id\":\"bob\",\"type\":\"text\",\"text\":\"hi\"}"}
            msg (backend/parse-incoming b req)]
        (is (= :text (:message-type msg)))
        (is (= "hi" (:text msg)))))

    (testing "缺少 sender_id 应返回 nil"
      (is (nil? (backend/parse-incoming b {:body "{\"text\":\"hello\"}"}))))

    (testing "缺少 text 且无其他类型应返回 nil"
      (is (nil? (backend/parse-incoming b {:body "{\"sender_id\":\"alice\"}"}))))

    (testing "空 text 应返回 nil"
      (is (nil? (backend/parse-incoming b {:body "{\"sender_id\":\"alice\",\"text\":\"   \"}"}))))

    (testing "JSON 解析错误应返回 nil"
      (is (nil? (backend/parse-incoming b {:body "not-json"}))))

    (testing "无 message_id 时应自动生成"
      (let [msg (backend/parse-incoming b {:body "{\"sender_id\":\"alice\",\"text\":\"hi\"}"})]
        (is (string? (:message-id msg)))
        (is (not (empty? (:message-id msg))))))))

(deftest parse-image-message-test
  (let [b (wb/make-webhook-backend {})]

    (testing "图片消息（URL）"
      (let [req {:body (str "{\"sender_id\":\"alice\","
                            "\"type\":\"image\","
                            "\"url\":\"https://x.com/img.jpg\","
                            "\"media_type\":\"image/jpeg\","
                            "\"caption\":\"看这张图\"}")}
            msg (backend/parse-incoming b req)]
        (is (= :image (:message-type msg)))
        (is (= "https://x.com/img.jpg" (:url msg)))
        (is (= "image/jpeg" (:media-type msg)))
        (is (= "看这张图" (:caption msg)))
        (is (nil? (:data msg)))))

    (testing "图片消息（base64 内联）"
      (let [req {:body "{\"sender_id\":\"alice\",\"type\":\"image\",\"data\":\"abc123\",\"media_type\":\"image/png\"}"}
            msg (backend/parse-incoming b req)]
        (is (= :image (:message-type msg)))
        (is (= "abc123" (:data msg)))
        (is (= "image/png" (:media-type msg)))))

    (testing "图片消息缺 url/data 应返回 nil"
      (is (nil? (backend/parse-incoming b {:body "{\"sender_id\":\"alice\",\"type\":\"image\",\"media_type\":\"image/jpeg\"}"}))))))

(deftest parse-file-message-test
  (let [b (wb/make-webhook-backend {})]

    (testing "文件消息"
      (let [req {:body (str "{\"sender_id\":\"alice\","
                            "\"type\":\"file\","
                            "\"url\":\"https://x.com/doc.pdf\","
                            "\"media_type\":\"application/pdf\","
                            "\"name\":\"report.pdf\"}")}
            msg (backend/parse-incoming b req)]
        (is (= :file (:message-type msg)))
        (is (= "https://x.com/doc.pdf" (:url msg)))
        (is (= "report.pdf" (:name msg)))
        (is (= "application/pdf" (:media-type msg)))))

    (testing "文件消息缺 url/data 应返回 nil"
      (is (nil? (backend/parse-incoming b {:body "{\"sender_id\":\"alice\",\"type\":\"file\",\"name\":\"x.pdf\"}"}))))))

(deftest parse-video-message-test
  (let [b (wb/make-webhook-backend {})]

    (testing "视频消息"
      (let [req {:body "{\"sender_id\":\"alice\",\"type\":\"video\",\"url\":\"https://x.com/v.mp4\",\"name\":\"clip.mp4\"}"}
            msg (backend/parse-incoming b req)]
        (is (= :video (:message-type msg)))
        (is (= "https://x.com/v.mp4" (:url msg)))
        (is (= "video/mp4" (:media-type msg)))))))

(deftest verify-request-test
  (testing "无 secret 时始终通过校验"
    (is (true? (backend/verify-request? (wb/make-webhook-backend {}) {:headers {}}))))

  (testing "有 secret 且 header 匹配时通过校验"
    (is (true? (backend/verify-request?
                (wb/make-webhook-backend {:secret "my-secret"})
                {:headers {"x-claw-secret" "my-secret"}}))))

  (testing "有 secret 但 header 不匹配时失败"
    (is (false? (backend/verify-request?
                 (wb/make-webhook-backend {:secret "my-secret"})
                 {:headers {"x-claw-secret" "wrong"}}))))

  (testing "有 secret 但 header 缺失时失败"
    (is (false? (backend/verify-request?
                 (wb/make-webhook-backend {:secret "my-secret"})
                 {:headers {}})))))

(deftest backend-id-test
  (is (= :webhook (backend/backend-id (wb/make-webhook-backend {})))))

(deftest send-message-no-callback-test
  (testing "无 callback-url 时 send-message! 应直接返回 {:ok true}"
    (is (true? (:ok (backend/send-message!
                     (wb/make-webhook-backend {})
                     {:recipient-id "alice" :text "hello"}))))))
