#!/usr/bin/env bb

;; sync-repos.clj - ワークスペース内の全リポジトリを同期
;;
;; 使い方:
;;   bb scripts/sync-repos.clj              # pull + clone
;;   bb scripts/sync-repos.clj --open       # + ワークスペースを開く
;;   bb scripts/sync-repos.clj --dry-run    # 実行せずに確認

(ns sync-repos
  (:require [babashka.fs :as fs]
            [babashka.process :refer [shell]]
            [cheshire.core :as json]
            [clojure.string :as str]))

;; =============================================================================
;; 設定
;; =============================================================================

(def config
  {:dev-dir (if (fs/windows?)
              "C:/dev"
              (str (System/getProperty "user.home") "/Dev"))
   :github-user "YOUR_GITHUB_USERNAME"  ; ← ここを変更
   :workspaces ["workspaces/example.code-workspace"]})

;; =============================================================================
;; ワークスペース読み込み
;; =============================================================================

(defn read-workspace
  "VS Code .code-workspace ファイルからリポジトリ一覧を取得"
  [workspace-path]
  (let [tower-dir (fs/parent (fs/parent workspace-path))
        content (slurp (str workspace-path))
        parsed (json/parse-string content true)
        folders (:folders parsed)]
    (->> folders
         (map :path)
         (map #(str/replace % "${workspaceFolder}/../.." (:dev-dir config)))
         (map #(str/replace % "../.." (str tower-dir))))))

(defn get-all-repos
  "全ワークスペースからリポジトリ一覧を取得"
  []
  (let [tower-dir (str (:dev-dir config) "/tower")]
    (->> (:workspaces config)
         (map #(str tower-dir "/" %))
         (filter fs/exists?)
         (mapcat read-workspace)
         distinct)))

;; =============================================================================
;; Git操作
;; =============================================================================

(defn git-pull
  "リポジトリをpull"
  [repo-path dry-run?]
  (if (fs/exists? (str repo-path "/.git"))
    (do
      (println (str "📥 Pulling: " (fs/file-name repo-path)))
      (when-not dry-run?
        (try
          (shell {:dir repo-path :out :string :err :string}
                 "git" "pull" "--rebase" "--autostash")
          (catch Exception e
            (println (str "⚠️  Failed: " (fs/file-name repo-path)))))))
    (println (str "⏭️  Skip (not a git repo): " repo-path))))

(defn git-clone
  "リポジトリをclone"
  [repo-name dry-run?]
  (let [repo-path (str (:dev-dir config) "/" repo-name)
        github-url (str "https://github.com/" (:github-user config) "/" repo-name ".git")]
    (when-not (fs/exists? repo-path)
      (println (str "📦 Cloning: " repo-name))
      (when-not dry-run?
        (try
          (shell {:dir (:dev-dir config) :out :string :err :string}
                 "git" "clone" github-url)
          (catch Exception e
            (println (str "⚠️  Clone failed: " repo-name))))))))

(defn pull-all-repos
  "全リポジトリをpull"
  [dry-run?]
  (let [repos (get-all-repos)]
    (println (str "\n🔄 Syncing " (count repos) " repositories...\n"))
    (doall (pmap #(git-pull % dry-run?) repos))
    (println "\n✅ Sync complete!")))

;; =============================================================================
;; VS Code操作
;; =============================================================================

(defn open-workspaces
  "ワークスペースをVS Codeで開く"
  []
  (let [tower-dir (str (:dev-dir config) "/tower")]
    (doseq [ws (:workspaces config)]
      (let [ws-path (str tower-dir "/" ws)]
        (when (fs/exists? ws-path)
          (println (str "📂 Opening: " ws))
          (shell "code" ws-path))))))

;; =============================================================================
;; メイン
;; =============================================================================

(defn -main [& args]
  (let [args-set (set args)
        dry-run? (contains? args-set "--dry-run")
        open? (contains? args-set "--open")]

    (when dry-run?
      (println "🔍 Dry-run mode (no changes will be made)\n"))

    (pull-all-repos dry-run?)

    (when open?
      (println "\n📂 Opening workspaces...")
      (open-workspaces))))

(apply -main *command-line-args*)
