(ns teodorlu.bb-timemachine-test
  (:require [babashka.fs :as fs]
            [babashka.process :as p]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.template :as template]
            [teodorlu.bb-timemachine :as timemachine]))

(set! *warn-on-reflection* true)

(def beginning-of-time "HEAD" ;; Use HEAD because GH Actions does a shallow clone
  #_"2bce149ff003d8c372db63717459ca8c3d241508")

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

(defn worktree-list []
  (:out (p/shell {:out :string :err :discard} "git worktree list")))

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
      (is (not (str/includes? (worktree-list) @!folder)))

      (timemachine/worktree-prune ".")))

  (testing "keep everything"
    (let [!folder (promise)]
      (timemachine/do-at beginning-of-time
        (fn [dir] (deliver !folder dir))
        {:delete-worktree-dir false
         :delete-worktree false})
      (is (fs/exists? @!folder))
      (is (str/includes? (worktree-list) @!folder))

      (timemachine/eject-worktree-folder "." @!folder)))
  )

(defn ^{:indent 1} do-at-sim 
  "Helper function that runs `do-at` in a sub process"
  [rev options assertion-fn]  
  (let [proc (p/process
              {:err :inherit}
              "bb" "-e"
              (pr-str
               (template/apply-template 
                '[REV OPTS]
                '(do
                   (require '[teodorlu.bb-timemachine :refer [do-at]])
                   (do-at REV
                          (fn [dir]
                            (println (str dir))
                            (println "Sleeping")
                            (flush)
                            (when (:sleep OPTS)
                              @(promise)))
                          OPTS))
                [rev options])))]
    (with-open [^java.io.BufferedReader reader (io/reader (:out proc))]
      (let [!folder (promise)]
        (try
          (let [dir (.readLine reader)]
            (is (= "Sleeping" (.readLine reader)))
            (is (fs/exists? dir))
            (deliver !folder dir)
            (assertion-fn {:proc proc :dir dir}))        
          (finally
            (when (p/alive? proc)
              (p/destroy proc))

            (timemachine/eject-worktree-folder "." @!folder)
            ))))))

(defn sigint 
  "Ctrl+C on Linux"
  [proc]
  (let [pid (.pid ^java.lang.ProcessImpl (:proc proc))]
    (p/shell "kill" "-INT" (str pid))))

(defn ^{:indent 1} do-at-interrupted
  [rev options assertion-fn]
  (do-at-sim rev (assoc options :sleep true) 
             (fn [{:keys [proc] :as env}]
               ;(p/destroy proc) ;; is SIGTERM like "kill -9 <PID>"
               (sigint proc)
               @proc
               (assertion-fn env))))

(deftest do-at-process-interruption
  (testing "by default, do-at deletes the worktree and the worktree folder"
    (do-at-interrupted beginning-of-time {}  
        (fn [{:keys [dir]}]
          (is (not (fs/exists? dir)))
          (is (not (str/includes? (worktree-list) dir))))))

  (testing "delete worktree, keep folder"
    (do-at-interrupted beginning-of-time 
                       {:delete-worktree-dir false}  
        (fn [{:keys [dir]}]
          (is (fs/exists? dir))
          (is (not (str/includes? (worktree-list) dir))))))

  (testing "keep everything"
    (do-at-interrupted beginning-of-time 
               {:delete-worktree-dir false
                :delete-worktree false}  
        (fn [{:keys [dir]}]
          (is (fs/exists? dir))
          (is (str/includes? (worktree-list) dir))))))

