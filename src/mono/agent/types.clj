(ns mono.agent.types)

;; Thinking Levels
(def thinking-levels #{:off :minimal :low :medium :high :xhigh})

;; Agent Message Roles
(def roles #{:user :assistant :system :tool :custom})

;; A basic message structure:
;; {:role :user
;;  :content "Hello"
;;  :timestamp 1625000000}

;; Agent Tool structure:
;; {:name "tool-name"
;;  :description "What it does"
;;  :params {:type "object" :properties {...}}
;;  :execute (fn [id params signal on-update] ...)}

;; Agent State:
;; {:system-prompt "..."
;;  :model "..."
;;  :thinking-level :medium
;;  :tools []
;;  :messages []
;;  :is-streaming false
;;  :stream-message nil
;;  :pending-tool-calls #{}
;;  :error nil}
