(ns mono.tui.logo
  (:require [mono.tui.color :as color]
            [mono.config :as config]))

(defn- build-logo-lines []
  [(str (color/get-ansi :cyan) "   ┌─┐┬  ┬   ┌┬┐┌─┐┌┐┌┌─┐")
   (str (color/get-ansi :cyan) "   │  │  │───││││ │││││ │")
   (str (color/get-ansi :cyan) "   └─┘┴─┘┴   ┴ ┴└─┘┘└┘└─┘")
   (str (color/get-ansi :cyan) "       ( λ AI Agent )" color/RESET)])

(defn print-welcome-logo!
  "打印应用启动 Logo 和欢迎信息"
  []
  (let [logo-lines (build-logo-lines)
        version    (str "v" config/version)
        tagline    (str (color/get-ansi :italic) (color/get-ansi :grey) config/tagline color/RESET)]
    (println)
    (doseq [line logo-lines]
      (println line))
    (println (str "                     " (color/get-ansi :yellow) version color/RESET " · " tagline))
    (println)
    (println (color/get-ansi :grey) "================================================================" color/RESET)
    (println)))
