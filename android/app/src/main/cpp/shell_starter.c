// Build 212: native shell starter (Shizuku-style daemonize BEFORE JVM).
// 211 forked after ART start and binder died after 0s. This tiny PIE is
// packaged as libaionlink_shell_starter.so, extracted to nativeLibraryDir,
// and exec'd via adbd shell. It forks, setsid, forks again, redirects
// stdio to the launch log, ignores SIGHUP, then execs app_process.
// Usage: libaionlink_shell_starter.so <apk-sourceDir> <package>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

static const char *LOG_PATH = "/data/local/tmp/aionlink-shell.log";
static const char *PID_PATH = "/data/local/tmp/aionlink-shell.pid";

static void log_line(const char *msg) {
    int fd = open(LOG_PATH, O_WRONLY | O_CREAT | O_APPEND, 0644);
    if (fd < 0) return;
    char buf[512];
    int n = snprintf(buf, sizeof(buf), "starter212 %s pid=%d ppid=%d sid=%d errno=%d\n",
                     msg, (int)getpid(), (int)getppid(), (int)getsid(0), errno);
    if (n > 0) { ssize_t w = write(fd, buf, (size_t)n); (void)w; }
    close(fd);
}

int main(int argc, char **argv) {
    if (argc < 3) { log_line("usage-fail need sourceDir pkg"); return 2; }
    const char *source_dir = argv[1];
    const char *pkg = argv[2];

    pid_t pid = fork();
    if (pid < 0) { log_line("fork1-fail"); return 1; }
    if (pid > 0) {
        // Parent: print daemon pid for launch proof, exit immediately so
        // the adbd stream can close without holding the shell.
        printf("starter:%d\n", (int)pid);
        fflush(stdout);
        _exit(0);
    }
    if (setsid() < 0) log_line("setsid-fail");
    signal(SIGHUP, SIG_IGN);

    pid = fork();
    if (pid < 0) { log_line("fork2-fail"); return 1; }
    if (pid > 0) _exit(0);

    umask(022);
    if (chdir("/") != 0) log_line("chdir-fail");

    int log_fd = open(LOG_PATH, O_WRONLY | O_CREAT | O_APPEND, 0644);
    int null_fd = open("/dev/null", O_RDONLY);
    if (null_fd >= 0) { dup2(null_fd, STDIN_FILENO); if (null_fd > 2) close(null_fd); }
    if (log_fd >= 0) {
        dup2(log_fd, STDOUT_FILENO);
        dup2(log_fd, STDERR_FILENO);
        if (log_fd > 2) close(log_fd);
    }
    // Close every other inherited fd (adbd stream sockets/pipes): holding
    // them is what tied the 209/210 shell to the ADB session.
    long max_fd = sysconf(_SC_OPEN_MAX);
    if (max_fd < 0 || max_fd > 4096) max_fd = 4096;
    for (int fd = 3; fd < max_fd; fd++) close(fd);

    int pid_fd = open(PID_PATH, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (pid_fd >= 0) {
        char buf[32];
        int n = snprintf(buf, sizeof(buf), "%d\n", (int)getpid());
        if (n > 0) { ssize_t w = write(pid_fd, buf, (size_t)n); (void)w; }
        close(pid_fd);
    }
    log_line("daemon-alive exec app_process");

    if (setenv("CLASSPATH", source_dir, 1) != 0) log_line("setenv-classpath-fail");
    char *const args[] = {
        "/system/bin/app_process", "/system/bin",
        "org.aionlink.open.ShellServiceMain", (char *)pkg, "protect", NULL
    };
    execv("/system/bin/app_process", args);
    log_line("exec-app_process-fail");
    return 1;
}
