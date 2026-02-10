(ns mono.agent.tools.glob
  (:require [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.nio.file FileSystems Files Path Paths]
           [java.util.stream Collectors]))

(defn- glob->path-matcher [pattern]
  (let [syntax-pattern (if (str/starts-with? pattern "glob:")
                         pattern
                         (str "glob:" pattern))]
    (.getPathMatcher (FileSystems/getDefault) syntax-pattern)))

(defn execute
  [tool-id {:keys [pattern path]}]
  (try
    (let [root-path (Paths/get (or path (System/getProperty "user.dir")) (into-array String []))
          matcher (glob->path-matcher pattern)
          results (-> (Files/walk root-path (into-array java.nio.file.FileVisitOption []))
                      (.filter #(.matches matcher (.relativize root-path %)))
                      (.map (reify java.util.function.Function
                              (apply [_ p] (.toString p))))
                      (.collect (Collectors/toList)))]
      {:content  [{:type :text :text (str/join "\n" results)}]
       :details  {:count (count results)}
       :is-error false})
    (catch Exception e
      {:content  [{:type :text :text (str "Glob error: " (.getMessage e))}]
       :is-error true})))

(def tool-definition
  {:name         "glob"
   :label        "glob"
   :description  "Find files using glob patterns (e.g. src/**/*.clj). Optional path defaults to current directory."
   :execute      execute
   :input-schema {:type       "object"
                  :properties {:pattern {:type "string" :description "Glob pattern"}
                               :path    {:type "string" :description "Directory to search in"}}
                  :required   ["pattern"]}})
