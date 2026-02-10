(ns mono.logger
  (:require [clojure.tools.logging :as log]
            [clojure.string :as str]
            [mono.tui.color :as color]))

(defn info [& msgs]
  (let [msg (str/join " " msgs)]
    (log/info msg)
    (println (color/colorize :green "[INFO]") msg)))

(defn warn [& msgs]
  (let [msg (str/join " " msgs)]
    (log/warn msg)
    (println (color/colorize :yellow "[WARN]") msg)))

(defn error [& msgs]
  (let [msg (str/join " " msgs)]
    (log/error msg)
    (println (color/colorize :red "[ERROR]") msg)))

(defn debug [& msgs]
  (let [msg (str/join " " msgs)]
    (log/debug msg)
    (println (color/colorize :blue "[DEBUG]") msg)))
