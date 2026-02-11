(ns mono.tui.color
  (:require [clojure.string :as str]))

(def ESC "\u001b[")
(def RESET (str ESC "0m"))

(def styles
  {:reset     "0m"
   :bold      "1m"
   :dim       "2m"
   :italic    "3m"
   :underline "4m"
   :blink     "5m"
   :reverse   "7m"
   :hidden    "8m"})

(def colors
  {:black   "30m"
   :red     "31m"
   :green   "32m"
   :yellow  "33m"
   :blue    "34m"
   :magenta "35m"
   :cyan    "36m"
   :white   "37m"
   :grey    "90m"})

(def bright-colors
  {:br-black   "90m"
   :br-red     "91m"
   :br-green   "92m"
   :br-yellow  "93m"
   :br-blue    "94m"
   :br-magenta "95m"
   :br-cyan    "96m"
   :br-white   "97m"})

(def bg-colors
  {:bg-black   "40m"
   :bg-red     "41m"
   :bg-green   "42m"
   :bg-yellow  "43m"
   :bg-blue    "44m"
   :bg-magenta "45m"
   :bg-cyan    "46m"
   :bg-white   "47m"})

(def all-ansi (merge styles colors bright-colors bg-colors))

(defn get-ansi [k]
  (when-let [code (get all-ansi k)]
    (str ESC code)))

(defn colorize [k text]
  (let [code (get-ansi k)]
    (if code
      (str code text RESET)
      text)))

(defn wrap-styles [text & keys]
  (let [codes (keep get-ansi keys)]
    (if (seq codes)
      (str (apply str codes) text RESET)
      text)))

(defn strip-ansi [text]
  (if (string? text)
    (str/replace text #"\u001b\[[0-9;]*m" "")
    text))
