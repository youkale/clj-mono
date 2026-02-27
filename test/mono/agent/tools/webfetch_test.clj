(ns mono.agent.tools.webfetch-test
  (:require [babashka.http-client :as http]
            [clojure.test :refer [deftest is testing]]
            [mono.agent.tools.webfetch :as webfetch]))

(deftest webfetch-execute-test
  (testing "defaults to markdown and upgrades http to https"
    (with-redefs [http/get (fn [url _opts]
                             (is (= "https://example.com" url))
                             {:status 200
                              :headers {"content-type" "text/html"}
                              :body "<h1>Title</h1><p>Hello <a href='https://x.dev'>link</a></p>"})]
      (let [result (webfetch/execute "wf1" {:url "http://example.com"})
            body (get-in result [:content 0 :text])]
        (is (false? (:is-error result)))
        (is (= "markdown" (get-in result [:details :format])))
        (is (re-find #"# Title" body))
        (is (re-find #"\[link\]\(https://x.dev\)" body)))))

  (testing "text format strips tags and keeps link target"
    (with-redefs [http/get (fn [_url _opts]
                             {:status 200
                              :headers {"content-type" "text/html"}
                              :body "<p>Read <a href='https://docs.dev'>docs</a></p>"})]
      (let [result (webfetch/execute "wf2" {:url "https://example.com" :format "text"})]
        (is (false? (:is-error result)))
        (is (= "Read docs (https://docs.dev)" (get-in result [:content 0 :text]))))))

  (testing "html format keeps raw html"
    (with-redefs [http/get (fn [_url _opts]
                             {:status 200
                              :headers {"content-type" "text/html"}
                              :body "<p>raw</p>"})]
      (let [result (webfetch/execute "wf3" {:url "https://example.com" :format "html"})]
        (is (false? (:is-error result)))
        (is (= "<p>raw</p>" (get-in result [:content 0 :text]))))))

  (testing "markdown keeps nested structure for list, quote and pre"
    (with-redefs [http/get (fn [_url _opts]
                             {:status 200
                              :headers {"content-type" "text/html"}
                              :body "<h2>Guide</h2><ul><li>One</li><li>Two<ul><li>Nested</li></ul></li></ul><blockquote><p>Remember this</p></blockquote><pre><code>echo hi\nexit 0</code></pre>"})]
      (let [result (webfetch/execute "wf-struct" {:url "https://example.com"})
            body (get-in result [:content 0 :text])]
        (is (false? (:is-error result)))
        (is (re-find #"## Guide" body))
        (is (re-find #"- One" body))
        (is (re-find #"> Remember this" body))
        (is (re-find #"```" body)))))

  (testing "text output removes markdown markers but keeps link urls"
    (with-redefs [http/get (fn [_url _opts]
                             {:status 200
                              :headers {"content-type" "text/html"}
                              :body "<h1>Title</h1><p>Visit <a href='https://docs.dev'>docs</a>.</p><ul><li>A</li></ul>"})]
      (let [result (webfetch/execute "wf-text" {:url "https://example.com" :format "text"})
            body (get-in result [:content 0 :text])]
        (is (false? (:is-error result)))
        (is (not (re-find #"^#" body)))
        (is (re-find #"docs \(https://docs.dev\)" body))
        (is (re-find #"A" body)))))

  (testing "invalid format returns error"
    (let [result (webfetch/execute "wf4" {:url "https://example.com" :format "xml"})]
      (is (:is-error result))
      (is (= "Error: 'format' must be one of markdown, text, html."
             (get-in result [:content 0 :text])))))

  (testing "non-2xx response returns error"
    (with-redefs [http/get (fn [_url _opts]
                             {:status 404
                              :headers {"content-type" "text/plain"}
                              :body "not found"})]
      (let [result (webfetch/execute "wf5" {:url "https://example.com"})]
        (is (:is-error result))
        (is (= "Error fetching URL: HTTP 404"
               (get-in result [:content 0 :text]))))))

  (testing "large payload is truncated with marker"
    (let [large-text (apply str (repeat 60000 "a"))]
      (with-redefs [http/get (fn [_url _opts]
                               {:status 200
                                :headers {"content-type" "text/plain"}
                                :body large-text})]
        (let [result (webfetch/execute "wf6" {:url "https://example.com" :format "text"})
              body (get-in result [:content 0 :text])]
          (is (false? (:is-error result)))
          (is (true? (get-in result [:details :truncated])))
          (is (>= (count body) 50000))
          (is (<= (count body) 50120))
          (is (re-find #"Content truncated to 50000 characters" body)))))))
