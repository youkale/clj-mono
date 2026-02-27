(ns mono.chat.state)

;; --- 全局状态 ---

(defonce settings      (atom {}))
(defonce active-spinner (atom nil))
(defonce view-mode     (atom :compact))
(defonce api-call-state (atom {:request nil :response nil :started-at nil}))
(defonce tool-state    (atom {}))
(defonce current-tier  (atom nil))
(defonce steering-queue (atom []))
(defonce abort-signal  (atom false))
(defonce text-buffer   (atom ""))
(defonce plan-approval-fn (atom nil))
(defonce question-handler-fn (atom nil))

(defonce plan-interceptor-registered? (atom false))
(defonce question-interceptor-registered? (atom false))
