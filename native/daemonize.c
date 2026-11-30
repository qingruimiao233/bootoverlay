/*
 * BootOverlay daemonize helper.
 *
 * The module starts its renderer from post-fs-data.sh. Processes that are still in the hook's
 * session get killed when the script finishes, so the renderer has to be detached properly:
 * fork, setsid, fork again, redirect stdio to the log and close every inherited descriptor.
 * The last descriptor step matters on real devices because Magisk waits for the pipes it handed
 * to the hook.
 *
 * Usage: daemonize <logfile> <command> [arguments...]
 *
 * Copyright (c) 2026 BootOverlay Project. Licensed under the Apache License, Version 2.0.
 */

#define _GNU_SOURCE

#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#define LOG_MODE 0644
#define OOM_SCORE_ADJUST "-1000"
#define MAX_CLOSED_FDS 4096

static void log_to_logfile(int log_fd) {
    if (log_fd < 0) {
        return;
    }
    dup2(log_fd, STDOUT_FILENO);
    dup2(log_fd, STDERR_FILENO);
    if (log_fd > STDERR_FILENO) {
        close(log_fd);
    }
}

static void redirect_stdin(void) {
    int null_fd = open("/dev/null", O_RDONLY);
    if (null_fd < 0) {
        return;
    }
    dup2(null_fd, STDIN_FILENO);
    if (null_fd > STDERR_FILENO) {
        close(null_fd);
    }
}

static void close_inherited_descriptors(void) {
    struct rlimit limit;
    long highest = 1024;
    if (getrlimit(RLIMIT_NOFILE, &limit) == 0 && limit.rlim_cur != RLIM_INFINITY
            && limit.rlim_cur > 0) {
        highest = (long) limit.rlim_cur;
    }
    if (highest > MAX_CLOSED_FDS) {
        highest = MAX_CLOSED_FDS;
    }
    for (long fd = STDERR_FILENO + 1; fd < highest; fd++) {
        close((int) fd);
    }
}

static void lower_oom_score(void) {
    int fd = open("/proc/self/oom_score_adj", O_WRONLY);
    if (fd < 0) {
        return;
    }
    ssize_t ignored = write(fd, OOM_SCORE_ADJUST, strlen(OOM_SCORE_ADJUST));
    (void) ignored;
    close(fd);
}

int main(int argc, char **argv) {
    if (argc < 3) {
        fprintf(stderr, "usage: %s <logfile> <command> [arguments...]\n", argv[0]);
        return 2;
    }

    const char *log_path = argv[1];

    pid_t pid = fork();
    if (pid < 0) {
        fprintf(stderr, "daemonize: first fork failed: %s\n", strerror(errno));
        return 1;
    }
    if (pid > 0) {
        /* The caller continues immediately; the grandchild does the work. */
        return 0;
    }

    /* New session, so the hook's process group can be cleaned up without killing us. */
    if (setsid() < 0) {
        /* Not fatal: the second fork below still detaches us from the session leader. */
    }

    pid = fork();
    if (pid < 0) {
        fprintf(stderr, "daemonize: second fork failed: %s\n", strerror(errno));
        return 1;
    }
    if (pid > 0) {
        _exit(0);
    }

    umask(022);
    if (chdir("/") != 0) {
        /* continue: an unusable cwd is not a reason to skip the overlay */
    }

    redirect_stdin();
    int log_fd = open(log_path, O_WRONLY | O_CREAT | O_APPEND, LOG_MODE);
    log_to_logfile(log_fd);
    close_inherited_descriptors();
    lower_oom_score();

    execv(argv[2], &argv[2]);

    fprintf(stderr, "daemonize: exec '%s' failed: %s\n", argv[2], strerror(errno));
    return 127;
}
