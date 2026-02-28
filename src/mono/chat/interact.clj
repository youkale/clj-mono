(ns mono.chat.interact
  (:require [cheshire.core :as json]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [mono.agent.storage :as storage]
            [mono.agent.tasks :as tasks]
            [mono.chat.orchestrator :as orchestrator]
            [mono.chat.state :as state]
            [mono.chat.ui-renderer :as ui-renderer]
            [mono.chat.ui-utils :as ui-utils]
            [mono.tui.autocomplete :as ac]
            [mono.tui.color :as color]
            [mono.tui.terminal :as term])
  (:import (org.jline.reader EndOfFileException UserInterruptException)))

;; --- 自动补全建议 ---

(defn checkout-suggestions [history]
  (mapv #(str (subs (:id %) 0 8)) history))

(defn command-suggestions [skills word]
  (let [built-ins ["/history" "/checkout" "/settings" "/model" "/status" "/tier" "/clear" "exit" "quit"]
        all-cmds  (distinct (concat built-ins (map #(str "/skill:" %) (keys skills))))]
    (if (and word (str/starts-with? word "/"))
      all-cmds
      (map #(if (str/starts-with? % "/") (subs % 1) %) all-cmds))))

(defn get-suggestions [session line-content word]
  (let [skills  (:skills session)
        history (:messages session)]
    (cond
      (and line-content (str/includes? line-content "/checkout "))
      (checkout-suggestions history)

      (or (and word (str/starts-with? word "/"))
          (and line-content (str/starts-with? line-content "/")))
      (command-suggestions skills word)

      :else
      ["/history" "/checkout" "/settings" "/model" "/status" "/tier" "/clear" "exit" "quit"])))

;; --- 输入读取 ---

(defn- toggle-view-mode! [reader]
  (let [new-mode (if (= @state/view-mode :compact) :detailed :compact)]
    (reset! state/view-mode new-mode)
    (println (ui-utils/grey (if (= new-mode :detailed) "已切换到详细模式" "已切换到紧凑模式")))
    (when (= new-mode :detailed)
      (ui-renderer/render-api-details!)
      (ui-renderer/render-pending-tool-output!))
    (flush)
    (term/redraw-prompt! reader)))

(defn get-prompt [_session]
  (let [plan-mode? (seq (filter #(#{"pending" "in_progress"} (:status %)) (tasks/get-tasks)))]
    (str (when plan-mode? (str (color/get-ansi :br-yellow) "[PLAN] " color/RESET))
         (color/get-ansi :br-blue) "mono" color/RESET "> ")))

(defn read-user-input
  ([reader session] (read-user-input reader session (get-prompt session)))
  ([reader session prompt]
   (try
      (term/bind-ctrl-o! reader #(toggle-view-mode! reader))
      (term/bind-esc! reader #(do
                               (reset! state/abort-signal true)
                               (println (ui-utils/grey "[interrupt] ESC pressed"))
                               (flush)
                               (term/redraw-prompt! reader)))
      (let [completer    (ac/make-completer (fn [line word] (get-suggestions session line word)))
            old-completer (.getCompleter reader)]
       (.setCompleter reader completer)
       (let [line (.readLine reader prompt)]
         (.setCompleter reader old-completer)
         line))
     (catch UserInterruptException e
       (when (str/blank? (.getPartialLine e)) "exit"))
     (catch EndOfFileException _ "exit")
     (catch Exception e
       (log/error e "Error reading input")))))

;; --- 权限控制 ---

(defn wildcard-match? [pattern s]
  ;; 先把 ** 替换为占位符，避免被单 * 的处理覆盖
  (let [regex (-> pattern
                  (str/replace "\\" "\\\\")
                  (str/replace "." "\\.")
                  (str/replace "+" "\\+")
                  (str/replace "^" "\\^")
                  (str/replace "$" "\\$")
                  (str/replace "{" "\\{")
                  (str/replace "}" "\\}")
                  (str/replace "(" "\\(")
                  (str/replace ")" "\\)")
                  (str/replace "|" "\\|")
                  (str/replace "[" "\\[")
                  (str/replace "]" "\\]")
                  (str/replace "**" "\u0000")          ; 占位符保护 **
                  (str/replace "*" "[^/]*")            ; 单 * 不跨目录
                  (str/replace "\u0000" "(?:[^/].*)?") ; ** 匹配相对路径（不以 / 开头），允许空串
                  (re-pattern))]
    (boolean (re-matches regex s))))

(defn allowed-by-config? [settings permission-str]
  (let [allowed (get-in settings [:permissions :allow] [])]
    (some #(wildcard-match? % permission-str) allowed)))

(defn ask-user-for-tool-permission [permission-str reader session]
  (ui-renderer/stop-spinner!)
  (println (str "\n" (color/get-ansi :br-yellow) "⚠ Agent wants to run: " color/RESET
                (color/get-ansi :bold) permission-str color/RESET))
  (print "Allow execution? (y/n/p - p for permanent): ")
  (flush)
  (let [input (str/lower-case (str/trim (or (read-user-input reader session "") "")))]
    (cond
      (or (= input "y") (= input "yes") (str/blank? input))
      :allow

      (= input "p")
      (do
        (storage/update-local-permissions! permission-str)
        (println (ui-utils/grey (str "Saved permanent permission: " permission-str)))
        :allow)

      :else
      :deny)))

(def ^:private custom-option-label "Type your own answer")

(defn- parse-selection-input [input option-count multiple?]
  (let [max-choice (inc option-count)
        normalized (str/trim (or input ""))
        tokens (if (str/blank? normalized)
                 ["1"]
                 (remove str/blank? (str/split normalized #"[\s,]+")))]
    (cond
      (and (not multiple?) (> (count tokens) 1))
      {:error "Please choose exactly one option."}

      :else
      (let [parsed (mapv #(try
                            (Integer/parseInt %)
                            (catch Exception _ nil))
                         tokens)]
        (cond
          (some nil? parsed)
          {:error "Please enter numeric option indexes."}

          (some #(or (< % 1) (> % max-choice)) parsed)
          {:error (str "Option index must be between 1 and " max-choice ".")}

          :else
          {:indexes (vec (distinct parsed))})))))

(defn- read-custom-answer [reader session]
  (let [answer (str/trim (or (read-user-input reader session "Type your own answer: ") ""))]
    (if (str/blank? answer)
      nil
      answer)))

(defn- ask-single-question! [reader session {:keys [header question options multiple]}]
  (ui-utils/print-separator (or header "Question") :yellow)
  (println question)
  (doseq [[idx {:keys [label description]}] (map-indexed vector options)]
    (printf "  %d. %s - %s\n" (inc idx) label description))
  (printf "  %d. %s\n" (inc (count options)) custom-option-label)
  (let [prompt (if multiple
                 "Select options (comma-separated, Enter defaults to 1): "
                 "Select option (Enter defaults to 1): ")]
    (loop []
      (let [input (read-user-input reader session prompt)
            parsed (parse-selection-input input (count options) multiple)]
        (if-let [err (:error parsed)]
          (do
            (println (ui-utils/grey err))
            (recur))
          (let [custom-idx (inc (count options))
                picks (:indexes parsed)
                custom-picked? (some #(= % custom-idx) picks)
                custom-answer (when custom-picked? (read-custom-answer reader session))]
            (if (and custom-picked? (nil? custom-answer))
              (do
                (println (ui-utils/grey "Custom answer cannot be empty."))
                (recur))
              (let [labels (reduce (fn [acc idx]
                                     (if (= idx custom-idx)
                                       (conj acc custom-answer)
                                       (conj acc (get-in options [(dec idx) :label]))))
                                   []
                                   picks)]
                {:header header
                 :question question
                 :answers labels}))))))))

(defn handle-question-tool! [args session]
  (let [questions (:questions args)
        reader @term/line-reader]
    (if (seq questions)
      (let [answers (mapv #(ask-single-question! reader session %) questions)
            payload {:answers answers}]
        {:intercepted? true
         :result {:content [{:type :text :text (json/generate-string payload)}]
                  :is-error false}})
      {:intercepted? true
       :result {:content [{:type :text :text "question tool requires a non-empty questions array."}]
                :is-error true}})))

(defn make-permission-checker [settings session]
  (fn [tool-name args]
    (let [permission-str (orchestrator/format-tool-label tool-name args)]
      (cond
        (allowed-by-config? settings permission-str)
        :allow

        (and (= tool-name "bash")
             (= (get settings :bash-permission) "allow"))
        :allow

        :else
        (ask-user-for-tool-permission permission-str @term/line-reader session)))))

;; --- Plan 审批 ---

(defn handle-plan-approval! [args session]
  (let [{:keys [steps rationale]} args]
    (ui-renderer/render-plan! steps rationale)
    (let [input (read-user-input @term/line-reader session "\nApprove this plan? (Y/n/comment): ")]
      (if (or (str/blank? input) (#{"y" "yes"} (str/lower-case input)))
        (do
          (log/info "Plan approved")
          {:intercepted? false})
        (do
          (log/info "Plan not approved, comment: " input)
          (swap! state/steering-queue conj {:role :user :content (str "I don't approve this plan. Feedback: " input)})
          {:intercepted? true
           :result {:content [{:type :text :text (str "Plan rejected by user: " input)}]
                    :is-error true}})))))

;; --- Follow-up 处理 ---

(defn process-follow-ups [session reader follow-ups agent-opts]
  (ui-utils/print-separator "Follow-up Suggestions" :yellow)
  (doseq [[idx f] (map-indexed vector follow-ups)]
    (printf (str (color/get-ansi :yellow) "  %d. " color/RESET "%s\n") (inc idx) f))
  (let [input (read-user-input reader session "\nRun follow-ups? (Y/n/index): ")]
    (cond
      (or (str/blank? input) (#{"y" "yes"} (str/lower-case input)))
      (do
        (println (ui-utils/grey "Running all follow-ups..."))
        (reduce (fn [s prompt]
                  (orchestrator/run-turn-with-ui s [{:role :user :content prompt}] agent-opts))
                session
                follow-ups))

      (and input (re-matches #"\d+" input))
      (let [idx (dec (Integer/parseInt input))]
        (if (and (>= idx 0) (< idx (count follow-ups)))
          (do
            (println (ui-utils/grey (str "Running suggestion #" (inc idx) "...")))
            (orchestrator/run-turn-with-ui session [{:role :user :content (nth follow-ups idx)}] agent-opts))
          session))

      :else session)))
