(ns mono.app
  (:require [mono.coding-agent.core :as coding-agent])
  (:gen-class))

(defn -main
  "Main entry point for the application, delegating to the coding agent."
  [& args]
  (apply coding-agent/-main args))
