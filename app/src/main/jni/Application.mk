APP_OPTIM := release
APP_PLATFORM := android-30
# The same source gives the same library on any computer: no build folder, git revision or compiler
# banner inside (see docs/verify.md).
override REV_ID := simbridge
APP_CFLAGS := -O3 -DPKGNAME=io/github/sparkcyf/voicesipagent/app/router -DCLSNAME=TProxy \
    -ffile-prefix-map=$(dir $(lastword $(MAKEFILE_LIST)))= -Qn
APP_LDFLAGS := -Wl,--build-id=none
