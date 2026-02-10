(ns mono.ai.utils.tokens)

(defn ceil [n]
  (Math/ceil n))

(defn estimate-tokens
  "A simple heuristic token estimator: characters / 4 for English text.
   For Clojure/Code, it's often more dense."
  [text]
  (if (string? text)
    (int (ceil (/ (count text) 4.0)))
    0))

(defn message-tokens [msg]
  (let [content (:content msg)]
    (if (vector? content)
      (reduce + (map (fn [c] (estimate-tokens (:text c))) content))
      (estimate-tokens content))))
