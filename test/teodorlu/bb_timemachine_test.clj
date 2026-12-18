(ns teodorlu.bb-timemachine-test
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [teodorlu.bb-timemachine :as timemachine]))

(set! *warn-on-reflection* true)

(def beginning-of-time "2bce149ff003d8c372db63717459ca8c3d241508")

(deftest worktree-add-remove
  (let [tempdir (fs/create-temp-dir)
        worktree-dir (str (fs/file tempdir beginning-of-time))
        worktree-list-dir #(when (fs/exists? worktree-dir)
                             (fs/list-dir worktree-dir))]
    (testing "At first, there are no files in the worktree folder"
      (is (empty? (worktree-list-dir))))

    (testing "After worktree-add, we can find our README in the worktree folder"
      (timemachine/worktree-add "." worktree-dir beginning-of-time)
      (try
        (is (contains? (set (map fs/file-name (worktree-list-dir)))
                       "deps.edn"))
        (finally
          (timemachine/worktree-remove "." worktree-dir))))

    (testing "After worktree-remove, the folder is empty."
      (is (empty? (worktree-list-dir))))))

(deftest worktree-remove-dirty
  (let [tempdir (fs/create-temp-dir)
        worktree-dir (str (fs/file tempdir beginning-of-time))]
    (timemachine/worktree-add "." worktree-dir beginning-of-time)
    (try
      (spit (fs/file worktree-dir "newfile.txt") "can you handle this?")
      (finally
        (timemachine/worktree-remove "." worktree-dir)))
    (is (not (fs/exists? worktree-dir)))))

(deftest do-at
  (is (= (timemachine/do-at beginning-of-time (constantly ::result))
         ::result))
  (is (contains? (timemachine/do-at beginning-of-time
                   (fn [dir]
                     (->> (fs/list-dir dir)
                          (map fs/file-name)
                          set)))
                 "deps.edn"))

  (testing "by default, do-at deletes the worktree and the worktree folder"
    (let [!folder (promise)]
      (timemachine/do-at beginning-of-time
        (fn [dir] (deliver !folder dir)))
      (is (not (fs/exists? @!folder)))))

  (testing "delete worktree, keep folder"
    (let [!folder (promise)]
      (timemachine/do-at beginning-of-time
        (fn [dir] (deliver !folder dir))
        {:delete-worktree-dir false})
      (is (fs/exists? @!folder))
      (is (not (str/includes? (:out (p/shell {:out :string :err :discard} "git worktree list"))
                              @!folder)))))

  (testing "keep everything"
    (let [!folder (promise)]
      (timemachine/do-at beginning-of-time
        (fn [dir] (deliver !folder dir))
        {:delete-worktree-dir false
         :delete-worktree false})
      (is (fs/exists? @!folder))
      (is (str/includes? (:out (p/shell {:out :string :err :discard} "git worktree list"))
                         @!folder))))

  )

(require '[babashka.process :as p]
         '[babashka.fs :as fs]
         '[clojure.java.io :as io])


(deftest do-at-process-interruption
  (let [proc (p/process
              {:err :inherit}
              "bb" "-e"
              (pr-str
               '(do
                  (require '[teodorlu.bb-timemachine :refer [do-at]])
                  (do-at "HEAD"
                         (fn [dir]
                           (println (str dir))
                           (println "Sleeping")
                           (flush)
                           @(promise))))))]
    (with-open [reader (io/reader (:out proc))]
      (try
        (let [dir (.readLine reader)]
          (is (= "Sleeping" (.readLine reader)))
          (is (fs/exists? dir))

          (p/destroy proc)
          @proc
          (is (not (fs/exists? dir))))        
        (finally
          (when (p/alive? proc)
            (p/destroy proc)))))))
