(ns mono.agent.tools.webfetch
  (:require [babashka.http-client :as http]
            [clojure.string :as str])
  (:import (org.jsoup Jsoup)
           (org.jsoup.nodes Document Element Node TextNode)))

(def ^:private max-chars 50000)
(def ^:private allowed-formats #{"markdown" "text" "html"})

(defn- truncate-content [s]
  (if (> (count s) max-chars)
    {:text (str (subs s 0 max-chars)
                "\n\n[Content truncated to " max-chars " characters]")
     :truncated true}
    {:text s
     :truncated false}))

(defn- maybe-upgrade-to-https [url]
  (if (str/starts-with? (str/lower-case url) "http://")
    (str "https://" (subs url 7))
    url))

(defn- valid-url? [url]
  (try
    (let [uri (java.net.URI. url)
          scheme (some-> (.getScheme uri) str/lower-case)]
      (and (contains? #{"http" "https"} scheme)
           (some? (.getHost uri))))
    (catch Exception _
      false)))

(defn- content-type [response]
  (some-> (or (get-in response [:headers "content-type"])
              (get-in response [:headers "Content-Type"]))
          str/lower-case))

(defn- html-response? [response body]
  (or (str/includes? (or (content-type response) "") "text/html")
      (re-find #"(?is)<html|<body|<div|<p|<h1|<h2|<h3" (or body ""))))

(defn- cleanup-markdown [s]
  (-> s
      (str/replace #"\r\n?" "\n")
      (str/replace #"[ \t]+\n" "\n")
      (str/replace #"\n{3,}" "\n\n")
      str/trim))

(declare nodes->markdown)

(defn- prefix-lines [prefix text]
  (->> (str/split-lines (or text ""))
       (map #(str prefix %))
       (str/join "\n")))

(defn- list-marker [list-type index]
  (if (= list-type :ol)
    (str index ". ")
    "- "))

(defn- node->markdown [^Node node state]
  (cond
    (instance? TextNode node)
    (.text ^TextNode node)

    (instance? Element node)
    (let [^Element el node
          tag (keyword (.normalName el))
          inner (nodes->markdown (.childNodes el) state)]
      (case tag
        :html inner
        :body inner
        :main inner
        :article inner
        :section inner

        :h1 (str "\n\n# " (cleanup-markdown inner) "\n")
        :h2 (str "\n\n## " (cleanup-markdown inner) "\n")
        :h3 (str "\n\n### " (cleanup-markdown inner) "\n")
        :h4 (str "\n\n#### " (cleanup-markdown inner) "\n")
        :h5 (str "\n\n##### " (cleanup-markdown inner) "\n")
        :h6 (str "\n\n###### " (cleanup-markdown inner) "\n")

        :p (str "\n\n" (cleanup-markdown inner) "\n")
        :div (str "\n" (cleanup-markdown inner) "\n")
        :br "\n"
        :hr "\n\n---\n"

        :a (let [href (str/trim (.attr el "href"))
                 title (cleanup-markdown inner)]
             (if (str/blank? href)
               title
               (str "[" title "](" href ")")))

        :strong (str "**" (cleanup-markdown inner) "**")
        :b (str "**" (cleanup-markdown inner) "**")
        :em (str "_" (cleanup-markdown inner) "_")
        :i (str "_" (cleanup-markdown inner) "_")
        :code (if (:in-pre? state)
                inner
                (str "`" (cleanup-markdown inner) "`"))

        :pre (let [raw (-> (.wholeText el)
                            (str/replace #"\r\n?" "\n")
                            str/trim)]
               (str "\n\n```\n" raw "\n```\n"))

        :blockquote (let [quote (cleanup-markdown inner)]
                      (str "\n\n" (prefix-lines "> " quote) "\n"))

        :img (let [alt (.attr el "alt")
                   src (.attr el "src")]
               (if (str/blank? src)
                 ""
                 (str "![" alt "](" src ")")))

        :ol (let [items (->> (.children el)
                             (filter #(= "li" (.normalName ^Element %)))
                             (map-indexed (fn [idx li]
                                            (node->markdown li (assoc state :list-type :ol :list-index (inc idx)))))
                             (str/join "\n"))]
              (str "\n\n" items "\n"))

        :ul (let [items (->> (.children el)
                             (filter #(= "li" (.normalName ^Element %)))
                             (map #(node->markdown % (assoc state :list-type :ul)))
                             (str/join "\n"))]
              (str "\n\n" items "\n"))

        :li (let [marker (list-marker (:list-type state) (or (:list-index state) 1))
                  line (cleanup-markdown inner)]
              (if (str/blank? line) "" (str marker line)))

        inner))

    :else
    ""))

(defn- nodes->markdown [nodes state]
  (->> nodes
       (map #(node->markdown % state))
       (str/join "")))

(defn- html->markdown [html]
  (let [^Document doc (Jsoup/parse (or html ""))
        body (.body doc)]
    (when body
      (let [targets (.select body "script,style,noscript")]
        (.remove targets)))
    (cleanup-markdown (nodes->markdown (if body (.childNodes body) []) {}))))

(defn- markdown->text [markdown]
  (-> markdown
      (str/replace #"\[([^\]]+)\]\(([^\)]+)\)" "$1 ($2)")
      (str/replace #"(?m)^#{1,6}\s*" "")
      (str/replace #"(?m)^>\s?" "")
      (str/replace #"(?m)^[-*]\s+" "")
      (str/replace #"(?m)^\d+\.\s+" "")
      (str/replace #"`([^`]+)`" "$1")
      (str/replace #"\*\*([^*]+)\*\*" "$1")
      (str/replace #"_([^_]+)_" "$1")
      cleanup-markdown))

(defn- html->text [html]
  (markdown->text (html->markdown html)))

(defn execute
  [_ {:keys [url format timeout]} & [_options]]
  (let [format (or format "markdown")
        timeout (or timeout 30)]
    (cond
      (str/blank? url)
      {:content [{:type :text :text "Error: 'url' is required."}]
       :is-error true}

      (not (contains? allowed-formats format))
      {:content [{:type :text :text "Error: 'format' must be one of markdown, text, html."}]
       :is-error true}

      (or (not (number? timeout)) (<= timeout 0) (> timeout 120))
      {:content [{:type :text :text "Error: 'timeout' must be a number between 1 and 120 seconds."}]
       :is-error true}

      :else
      (let [final-url (maybe-upgrade-to-https url)]
        (if-not (valid-url? final-url)
          {:content [{:type :text :text "Error: 'url' must be a fully-formed HTTP/HTTPS URL."}]
           :is-error true}
          (try
            (let [response (http/get final-url {:as :text
                                                :throw false
                                                :headers {"User-Agent" "clj-mono-webfetch/1.0"}
                                                :timeout (long (* 1000 timeout))})
                  status (:status response)
                  body (or (:body response) "")]
              (if (<= 200 status 299)
                (let [rendered (cond
                                 (= format "html") body
                                 (html-response? response body)
                                 (if (= format "text")
                                   (html->text body)
                                   (html->markdown body))
                                 :else body)
                      {:keys [text truncated]} (truncate-content rendered)]
                  {:content [{:type :text :text text}]
                   :details {:url final-url
                             :status status
                             :format format
                             :truncated truncated}
                   :is-error false})
                {:content [{:type :text
                            :text (str "Error fetching URL: HTTP " status)}]
                 :is-error true}))
            (catch Exception e
              {:content [{:type :text :text (str "Error fetching URL: " (ex-message e))}]
               :is-error true})))))))

(def tool-definition
  {:name "webfetch"
   :label "webfetch"
   :description "Fetch content from a URL and return it as markdown, text, or html."
   :execute execute
   :input-schema {:type "object"
                  :properties {:url {:type "string"
                                     :description "Fully-formed URL to fetch"}
                               :format {:type "string"
                                        :enum ["markdown" "text" "html"]
                                        :description "Output format, defaults to markdown"}
                               :timeout {:type "number"
                                         :description "Request timeout in seconds (1-120), defaults to 30"}}
                  :required ["url"]}})
