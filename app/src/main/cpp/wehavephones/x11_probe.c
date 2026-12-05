#include <dlfcn.h>
#include <errno.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

int main(void) {
    const char *tmp = getenv("TMPDIR"), *display = getenv("DISPLAY");
    if (!tmp || !display) return 1;
    fprintf(stderr, "[X11 probe] DISPLAY=%s TMPDIR=%s\n", display, tmp);
    alarm(8);
    struct sockaddr_un addr = {.sun_family = AF_UNIX};
    if (snprintf(addr.sun_path, sizeof(addr.sun_path), "%s/.X11-unix/X0", tmp) >= (int)sizeof(addr.sun_path)) return 2;
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0 || connect(fd, (struct sockaddr *)&addr, sizeof(addr)) < 0)
        fprintf(stderr, "[X11 probe] Socket: %s\n", strerror(errno));
    else fprintf(stderr, "[X11 probe] Socket: connected\n");
    if (fd >= 0) close(fd);
    const char *libs[] = {"libXext.so", "libX11.so"};
    for (int i = 0; i < 2; i++) {
        void *lib = dlopen(libs[i], RTLD_NOW);
        fprintf(stderr, "[X11 probe] %s: %s\n", libs[i], lib ? "loaded" : dlerror());
        if (lib && i == 1) {
            void *(*open_display)(const char *) = (void *(*)(const char *))dlsym(lib, "XOpenDisplay");
            void *display_handle = open_display ? open_display(NULL) : NULL;
            fprintf(stderr, "[X11 probe] XOpenDisplay: %s\n",
                    display_handle ? "handshake succeeded" : "failed");
            unsigned long *(*mapping)(void *, unsigned char, int, int *) = dlsym(lib, "XGetKeyboardMapping");
            if (display_handle && mapping) {
                int per = 0;
                unsigned long *a = mapping(display_handle, 38, 1, &per);
                int ok = a && per == 2 && a[0] == 'a' && a[1] == 'A';
                fprintf(stderr, "[X11 probe] Keyboard mapping for keycode 38 (a/A): %s (%d keysyms)\n", ok ? "OK" : "FAILED", per);
            }
        }
    }
    return 0;
}
