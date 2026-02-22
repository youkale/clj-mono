(defproject clj-mono "0.1.0-SNAPSHOT"
  :description "Clojure rewrite of pi-mono"
  :dependencies [[org.clojure/clojure "1.12.4"]
                 [org.clojure/tools.logging "1.3.1"]
                 [ch.qos.logback/logback-classic "1.5.28"]
                 [org.fusesource.jansi/jansi "2.4.2"]
                 [org.babashka/http-client "0.4.23"]
                 [cheshire "6.1.0"]
                 [org.babashka/cli "0.8.67"]
                 [org.jline/jline-terminal "3.30.6"]
                 [org.jline/jline-terminal-jni "3.30.6"]
                 [org.jline/jline-reader "3.30.6"]
                 [listora/again "1.0.0"]
                 [babashka/process "0.6.25"]
                 [babashka/fs "0.5.31"]
                 [http-kit "2.7.0"]
                 [ring/ring-core "1.12.2"]]
  :main ^:skip-aot mono.coding-agent.core
  :target-path "target/%s"
  :aliases {"start" ["trampoline" "run"]
            "claw"  ["trampoline" "run" "-m" "mono.claw.core"]}
  :profiles {:uberjar {:aot :all
                       :jvm-opts ["-Dclojure.compiler.direct-linking=true"]}})
