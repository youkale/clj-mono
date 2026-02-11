(ns mono.coding-agent.ui-renderer
  (:require [mono.coding-agent.state :as state]
            [mono.coding-agent.ui-utils :as ui-utils]
            [mono.tui.color :as color]
            [mono.tui.components :as comps]
            [mono.tui.core :as tui]))

(defn render-api-summary! [title m]
  (run! println (ui-utils/format-api-summary-lines title m)))

(defn render-api-details! []
  (when-let [req (:request @state/api-call-state)]
    (render-api-summary! "API 请求" req))
  (when-let [resp (:response @state/api-call-state)]
    (render-api-summary! "API 响应" resp)))

(defn render-tool-lines! [lines]
  (doseq [line lines]
    (println (ui-utils/format-tool-line line))))

(defn render-pending-tool-output! []
  (let [width (ui-utils/output-width)]
    (doseq [[tool-id t-state] @state/tool-state]
      (let [lines     (:lines t-state)
            shown     (:shown t-state)
            remaining (drop shown lines)]
        (when (seq remaining)
          (render-tool-lines! (ui-utils/wrap-lines remaining width))
          (swap! state/tool-state assoc-in [tool-id :shown] (count lines)))))))

(defn render-tool-summary! [label color-key]
  (println (str (color/get-ansi color-key) "⏺" color/RESET " " label)))

(defn stop-spinner! []
  (when-let [s @state/active-spinner]
    (tui/remove-component! s)
    (reset! state/active-spinner nil)))

(defn start-spinner! [label]
  (stop-spinner!)
  (let [s (comps/make-spinner label (atom 0))]
    (reset! state/active-spinner s)
    (tui/add-component! s)))

(defn render-plan! [steps rationale]
  (ui-utils/print-separator "PROPOSED PLAN" :br-yellow)
  (println (str (color/get-ansi :italic) (ui-utils/grey (str "Rationale: " rationale))))
  (println)
  (doseq [[idx step] (map-indexed vector steps)]
    (printf (str (color/get-ansi :br-yellow) "%d. " color/RESET "%s\n") (inc idx) step))
  (ui-utils/print-separator "" :br-yellow))
