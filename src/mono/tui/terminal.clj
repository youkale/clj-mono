(ns mono.tui.terminal
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [mono.tui.color :as color])
  (:import (org.fusesource.jansi AnsiConsole)
           (org.jline.keymap KeyMap)
           (org.jline.reader LineReader LineReader$Option LineReaderBuilder Reference Widget)
           (org.jline.reader.impl DefaultParser)
           (org.jline.reader.impl.history DefaultHistory)
           (org.jline.terminal TerminalBuilder)
           (org.jline.terminal.impl DumbTerminal)))

(defonce terminal (atom nil))
(defonce line-reader (atom nil))

(defn- build-system-terminal
  "Build a system terminal via JLine. Requires direct terminal access —
   when running under Leiningen, use `lein trampoline run` (or `lein start`)."
  []
  (let [t (-> (TerminalBuilder/builder)
              (.system true)
              (.build))]
    (when (instance? DumbTerminal t)
      (log/warn (str "Detected dumb terminal — tab completion and line editing will not work.\n"
                     "If running via Leiningen, use: lein trampoline run  (or: lein start)")))
    t))

(defn- make-parser
  "Create a parser that treats common delimiters as word boundaries,
   so completion triggers on the right word fragment."
  []
  (proxy [DefaultParser] []
    (isDelimiterChar [buffer pos]
      (let [c (.charAt ^CharSequence buffer (int pos))]
        (boolean (#{\space \tab \return \newline \, \{ \} \( \) \[ \] \/ \:} c))))))

(defn init-terminal! []
  (when-not @terminal
    (let [t       (build-system-terminal)
          history (DefaultHistory.)
          parser  (make-parser)
          lr      (doto (-> (LineReaderBuilder/builder)
                            (.terminal t)
                            (.history history)
                            (.parser parser)
                            (.build))
                    ;; TAB always triggers completion, never inserts a literal tab
                    (.unsetOpt LineReader$Option/INSERT_TAB)
                    ;; Prevent JLine from interpreting '!' as history expansion
                    (.setOpt LineReader$Option/DISABLE_EVENT_EXPANSION)
                    ;; History management
                    (.setOpt LineReader$Option/HISTORY_REDUCE_BLANKS)
                    (.setOpt LineReader$Option/HISTORY_IGNORE_DUPS)
                    ;; Empty WORDCHARS so only our parser delimiters matter
                    (.setVariable LineReader/WORDCHARS ""))]
      (reset! terminal t)
      (reset! line-reader lr))))

(def ESC color/ESC)

(defn cursor-up [n] (when (> n 0) (print (str ESC n "A"))))
(defn cursor-down [n] (when (> n 0) (print (str ESC n "B"))))
(defn cursor-to-column [n] (print (str ESC n "G")))
(defn clear-line [] (print (str ESC "2K")))
(defn clear-screen [] (print (str ESC "2J" ESC "H")))
(defn clear-to-end [] (print (str ESC "0J")))
(defn hide-cursor [] (print (str ESC "?25l")))
(defn show-cursor [] (print (str ESC "?25h")))
(defn save-cursor [] (print (str ESC "s")))
(defn restore-cursor [] (print (str ESC "u")))

(defn flush-terminal [] (flush))

(defn get-terminal-width []
  (or (when-let [t @terminal]
        (let [w (.getColumns (.getSize t))]
          (when (pos? w) w)))
      (try
        (let [width (AnsiConsole/getTerminalWidth)]
          (if (pos? width) width 80))
        (catch Exception _
          ;; Fallback to tput if Jansi fails
          (try
            (let [pb (ProcessBuilder. ["tput" "cols"])
                  p (.start pb)]
              (if (zero? (.waitFor p))
                (Integer/parseInt (str/trim (slurp (.getInputStream p))))
                80))
            (catch Exception _ 80))))))

(defn get-terminal-height []
  (or (when-let [t @terminal]
        (let [h (.getRows (.getSize t))]
          (when (pos? h) h)))
      (try
        (let [pb (ProcessBuilder. ["tput" "lines"])
              p (.start pb)]
          (if (zero? (.waitFor p))
            (Integer/parseInt (str/trim (slurp (.getInputStream p))))
            24))
        (catch Exception _ 24))))

(defn get-terminal-dimensions []
  {:width (get-terminal-width)
   :height (get-terminal-height)})

(defonce ctrl-o-bound (atom false))
(defonce esc-bound (atom false))

(defn bind-ctrl-o!
  [^LineReader reader f]
  (when (compare-and-set! ctrl-o-bound false true)
    (let [widget-name "mono-toggle-view"]
      (.put (.getWidgets reader)
            widget-name
            (reify Widget
              (apply [_]
                (f)
                true)))
      (let [keymap (or (.getKeyMap reader)
                       (.get (.getKeyMaps reader) LineReader/MAIN))]
        (if keymap
          (.bind ^KeyMap keymap (Reference. widget-name) (KeyMap/ctrl \o))
          (log/warn "Could not find KeyMap to bind Ctrl+O - detailed mode toggle via Ctrl+O will be disabled."))))))

(defn bind-esc!
  [^LineReader reader f]
  (when (compare-and-set! esc-bound false true)
    (let [widget-name "mono-interrupt"]
      (.put (.getWidgets reader)
            widget-name
            (reify Widget
              (apply [_]
                (f)
                true)))
      (let [keymap (or (.getKeyMap reader)
                       (.get (.getKeyMaps reader) LineReader/MAIN))]
        (if keymap
          (.bind ^KeyMap keymap (Reference. widget-name) "\u001b")
          (log/warn "Could not find KeyMap to bind ESC - interrupt via ESC will be disabled."))))))

(defn redraw-prompt! [^LineReader reader]
  (try
    (.callWidget reader "redisplay")
    (catch Exception _ nil)))
