(ns teodorlu.bb-timemachine
  "Run Clojure functions and shell commands back in time"
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.string :as str]))

(def default-opts
  {:delete-worktree true
   :delete-worktree-dir true})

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

(defn worktree-prune [dir]
  (p/shell {:dir dir :out :discard :err :discard}
           "git worktree prune"))

(defn eject-worktree-folder [dir worktree-dir]
  (fs/delete (fs/file worktree-dir ".git")) ; now it's a normal folder
  (worktree-prune dir) ; and now the dangling reference is gone.
  )

(defn ^{:indent 1} do-at
  "Run a function with access to this Git repo at a previous point in time

  git-revision: eg HEAD or 91fa7c32 or a branch name
  handle-fn: function of directory where repo is available
  opts: map of keys :delete-worktree and :delete-worktree-dir"
  ([git-revision handle-fn]
   (do-at git-revision handle-fn nil))
  ([git-revision handle-fn opts]
   (let [{:keys [delete-worktree delete-worktree-dir]} (merge default-opts opts)
         tempdir (fs/create-temp-dir)
         repo-dir "."
         sha (rev-parse repo-dir git-revision)
         worktree-dir (str (fs/file tempdir sha))]
     (worktree-add repo-dir worktree-dir sha)
     (try
       (handle-fn worktree-dir)
       (finally
         (cond
           delete-worktree-dir
           (worktree-remove repo-dir worktree-dir)

           (and delete-worktree (not delete-worktree-dir))
           (eject-worktree-folder repo-dir worktree-dir)

           :else nil)
         )))))

(defn ^{:indent 1 :export true} timemachine
  "Entrypoint from babashka tasks.

  Intended to be used like this:

    bb timemachine HEAD -- ls
    bb timemachine HEAD -- pwd
    bb timemachine HEAD -- bb test"
  [revision _ & shell-command-args]
  (do-at revision
    (fn [dir] (apply p/shell {:dir dir} shell-command-args))))
