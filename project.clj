(defproject clj-mono "0.1.0-SNAPSHOT"
  :description "Clojure rewrite of pi-mono"
  :dependencies [[org.clojure/clojure "1.12.4"]
                 [org.clojure/tools.logging "1.3.1"]
                 [ch.qos.logback/logback-classic "1.5.28"]
                 [org.fusesource.jansi/jansi "2.4.2"]
                 [clj-http "3.13.1"]
                 [cheshire "6.1.0"]
                 [org.clojure/tools.cli "1.1.250"]]
  :main ^:skip-aot mono.coding-agent.core
  :target-path "target/%s"
  :profiles {:uberjar {:aot :all
                       :jvm-opts ["-Dclojure.compiler.direct-linking=true"]}})
