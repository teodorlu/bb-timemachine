(ns teodorlu.bb-timemachine
  "Run Clojure functions and shell commands back in time"
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.java.shell :as shell]
            [clojure.string :as str]))

(def default-opts
  {:delete-worktree true
   :delete-worktree-dir true})

(defn rev-parse [dir git-revision]
  (-> (p/shell {:out :string :err :discard :dir dir}
               "git rev-parse" git-revision)
      :out str/trim))

(defn with-error-output [{:keys [exit out err]}]
  (when-not (zero? exit)
    (println "Process failed with" exit "status")
    (println out
    (println err))))

(defn worktree-add [dir path commit-ish]
  (with-error-output (shell/sh "git" "worktree" "add" path commit-ish :dir dir)))

(defn worktree-remove [dir worktree]
  (shell/sh "git" "worktree" "remove" "--force" worktree :dir dir))

(defn worktree-prune [dir]
  (shell/sh "git" "worktree" "prune" :dir dir))

(defn eject-worktree-folder [dir worktree-dir]
  (let [worktree-git-dir (fs/file worktree-dir ".git")]    
    (when (fs/exists? worktree-git-dir)
      (fs/delete worktree-git-dir))) ; now it's a normal folder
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
         worktree-dir (str (fs/file tempdir sha))
         _ (worktree-add repo-dir worktree-dir sha)
         cleanup-fn (fn []
                      (cond
                        delete-worktree-dir
                        (worktree-remove repo-dir worktree-dir)

                        (and delete-worktree (not delete-worktree-dir))
                        (eject-worktree-folder repo-dir worktree-dir)

                        :else nil))
         runtime (Runtime/getRuntime)
         hook (Thread. cleanup-fn)]     
     (.addShutdownHook runtime hook)
     (try 
       (handle-fn worktree-dir)
       (finally
         (cleanup-fn)
         (.removeShutdownHook runtime hook))))))

(defn ^{:indent 1 :export true} timemachine
  "Entrypoint from babashka tasks.

  Intended to be used like this:

    bb timemachine HEAD -- ls
    bb timemachine HEAD -- pwd
    bb timemachine HEAD -- bb test"
  [revision _ & shell-command-args]
  (do-at revision
    (fn [dir] (apply p/shell {:dir dir} shell-command-args))))
