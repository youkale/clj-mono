(ns mono.app
  (:require [mono.chat.core :as chat])
  (:gen-class))

(defn -main
  "Main entry point for the application, delegating to the coding agent."
  [& args]
  (apply chat/-main args))
