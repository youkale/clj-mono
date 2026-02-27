(ns mono.claw.session
  "IM 会话管理：create/load/save，TTL 过期处理。
   复用 mono.agent.storage 进行磁盘持久化。"
  (:require [clojure.tools.logging :as log]
            [mono.agent.storage :as storage]))

(def ^:private session-ttl-ms
  "Session 有效期：24 小时（毫秒）。"
  (* 24 60 60 1000))

(defn- session-key
  "根据 IM 消息确定 session key。
   群组消息用 channel-id，私聊用 sender-id。"
  [{:keys [sender-id channel-id]}]
  (or channel-id sender-id))

(defn- expired?
  "检查 session 是否已过 TTL。"
  [session]
  (let [updated (:updated-at session 0)]
    (> (- (System/currentTimeMillis) updated) session-ttl-ms)))

(defn- new-session
  "创建全新 session。"
  [settings im-msg]
  (let [k (session-key im-msg)]
    {:id         k
     :channel-id (:channel-id im-msg)
     :platform   (:platform im-msg :webhook)
     :messages   []
     :model-id   (or (:model-id settings) "claude-haiku-4-5-20251001")
     :provider-id (or (:provider-id settings) "anthropic")
     :created-at (System/currentTimeMillis)
     :updated-at (System/currentTimeMillis)}))

(defn get-or-create-session!
  "从磁盘加载 session，若不存在或已超过 TTL 则新建。
   返回 session map。"
  [settings im-msg]
  (let [k    (session-key im-msg)
        disk (storage/load-session (str "claw-" k))]
    (cond
      (nil? disk)
      (do
        (log/info "Creating new claw session:" k)
        (new-session settings im-msg))

      (expired? disk)
      (do
        (log/info "Claw session expired, resetting:" k)
        (new-session settings im-msg))

      :else
      (do
        (log/debug "Loaded claw session:" k "messages:" (count (:messages disk)))
        disk))))

(defn update-and-save-session!
  "追加新消息到 session，更新 updated-at，持久化到磁盘。
   返回更新后的 session。"
  [session new-messages]
  (let [updated (-> session
                    (update :messages into new-messages)
                    (assoc :updated-at (System/currentTimeMillis)))]
    (storage/save-session! (str "claw-" (:id session)) updated)
    updated))

(comment
  ;; 测试新建 session
  (let [settings {:model-id "claude-haiku-4-5-20251001" :provider-id "anthropic"}
        im-msg   {:sender-id "alice" :text "hello" :platform :webhook
                  :timestamp (System/currentTimeMillis)}]
    (get-or-create-session! settings im-msg))

  ;; 测试 TTL 过期检测
  (expired? {:updated-at (- (System/currentTimeMillis) (* 25 60 60 1000))})
  ;; => true
  )
