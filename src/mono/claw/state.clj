(ns mono.claw.state
  "claw 全局状态 atom：settings 与 HTTP server 句柄。")

;; claw 运行配置，包含 :port, :secret, :callback-url 等键
(defonce settings (atom {}))

;; httpkit server 停机函数，由 start-server! 设置，stop-server! 调用
(defonce server (atom nil))
