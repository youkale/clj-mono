(ns mono.tui.protocols)

(defprotocol TUIComponent
  (render [this width] "Returns a vector of strings representing the lines to be rendered"))
