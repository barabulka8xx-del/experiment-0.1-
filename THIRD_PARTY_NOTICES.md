# Third-party notices

EMPTY WORLD v0.4 uses the following components for its optional local Linux userland:

- PRoot v5.1.107.96 (Termux fork), GPL-2.0-or-later. Built from source by `scripts/proot/build.sh`; source: https://github.com/termux/proot
- talloc 2.5.0, LGPL-3.0-or-later. Source: https://www.samba.org/ftp/talloc/
- Android build helper portions in `scripts/proot/` are adapted from tessera-linux, GPL-3.0-or-later: https://github.com/daryan044/tessera-linux

The Debian root filesystem is downloaded on-device from the debuerreotype Debian image artifacts. Debian packages retain their respective licenses.
