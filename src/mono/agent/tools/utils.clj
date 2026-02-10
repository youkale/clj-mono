(ns mono.agent.tools.utils)

(defn tool-definition->llm
  "Converts internal tool definition to LLM-compatible format (Anthropic style)."
  [tool]
  {:name (:name tool)
   :description (:description tool)
   :input_schema (or (:input-schema tool)
                    ;; Default schema if not provided
                    {:type "object"
                     :properties {}
                     :required []})})

