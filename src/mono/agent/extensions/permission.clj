(ns mono.agent.extensions.permission
  (:require [clojure.tools.logging :as log]
            [mono.agent.event-bus :as bus]))

(defonce ^:private permission-checker (atom nil))
(defonce ^:private registered? (atom false))

(defn- interceptor [event]
  (let [{:keys [tool-name arguments]} event]
    (if-let [checker @permission-checker]
      (let [res (checker tool-name arguments)]
        (if (= res :deny)
          {:intercepted? true
           :result {:content [{:type :text :text (str "Permission denied: Execution of " tool-name " was rejected.")}]
                    :is-error true}}
          {:intercepted? false}))
      {:intercepted? false})))

(defn init! [checker-fn]
  (reset! permission-checker checker-fn)
  (when-not @registered?
    (bus/subscribe! :tool-execution-start interceptor {:priority 0 :id "permission-guard"})
    (reset! registered? true))
  (log/info "Permission extension initialized"))
