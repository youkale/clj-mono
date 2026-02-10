(ns mono.ai.protocols)

(defprotocol AIProvider
  "Protocol for AI message providers"
  (stream-simple [this model context options]
    "Streams a completion from the AI provider"))
