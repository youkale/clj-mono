(ns mono.tui.core
  (:require [mono.tui.terminal :as term]
            [mono.tui.protocols :as proto]))

(defonce tui-state (atom {:components []
                          :last-rendered-lines 0}))

(defn- render-all [components width]
  (flatten (map #(proto/render % width) components)))

(defn refresh! []
  (let [{:keys [components last-rendered-lines]} @tui-state
        width (term/get-terminal-width)
        new-lines (render-all components width)
        new-count (count new-lines)]

    ;; Move up and clear previous lines
    (when (> last-rendered-lines 0)
      (term/cursor-up last-rendered-lines)
      (term/clear-to-end))

    ;; Render new lines
    (doseq [line new-lines]
      (println line))

    (swap! tui-state assoc :last-rendered-lines new-count)))

(defn add-component! [comp]
  (swap! tui-state update :components conj comp)
  (refresh!))

(defn remove-component! [comp]
  (swap! tui-state update :components (fn [cs] (filterv #(not= % comp) cs)))
  (refresh!))

(defn clear! []
  (let [{:keys [last-rendered-lines]} @tui-state]
    (when (> last-rendered-lines 0)
      (term/cursor-up last-rendered-lines)
      (term/clear-to-end))
    (reset! tui-state {:components [] :last-rendered-lines 0})))

;; Background spinner tick helper
(defonce spinner-thread (atom nil))

(defn start-spinner-loop! []
  (when-not @spinner-thread
    (reset! spinner-thread
            (future
              (while true
                (Thread/sleep 100)
                (let [comps (:components @tui-state)]
                  (doseq [c comps]
                    (when (and (map? c) (contains? c :frame-atom))
                      (swap! (:frame-atom c) inc)))
                  (when (some #(and (map? %) (contains? % :frame-atom)) comps)
                    (refresh!))))))))

(defn stop-spinner-loop! []
  (when-let [f @spinner-thread]
    (future-cancel f)
    (reset! spinner-thread nil)))
