(ns teodorlu.bb-timemachine
  "Run Clojure functions and shell commands back in time"
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.string :as str]))

(defn rev-parse [dir git-revision]
  (-> (p/shell {:out :string :err :discard :dir dir}
               "git rev-parse" git-revision)
      :out str/trim))

(defn worktree-add [dir path commit-ish]
  (p/shell {:dir dir :out :discard :err :discard}
           "git worktree add" path commit-ish))

(defn worktree-remove [dir worktree]
  (p/shell {:dir dir :out :discard :err :discard}
           "git worktree remove --force" worktree))

(defn ^{:indent 1} do-at
  "Run a function with access to this Git repo at a previous point in time

  git-revision: eg HEAD or 91fa7c32 or a branch name
  handle-fn: function of directory where repo is available"
  [git-revision handle-fn]
  (let [tempdir (fs/create-temp-dir)
        repo-dir "."
        sha (rev-parse repo-dir git-revision)
        worktree-dir (str (fs/file tempdir sha))]
    (worktree-add repo-dir worktree-dir sha)
    (try
      (handle-fn worktree-dir)
      (finally
        (worktree-remove repo-dir worktree-dir)))))

(defn ^{:indent 1 :export true} timemachine
  "Entrypoint from babashka tasks.

  Intended to be used like this:

    bb timemachine HEAD -- ls
    bb timemachine HEAD -- pwd
    bb timemachine HEAD -- bb test"
  [revision _ & shell-command-args]
  (do-at revision
    (fn [dir] (apply p/shell {:dir dir} shell-command-args))))
