#!/bin/sh
# 把打好的程序排成 deb：deb.sh 程序文件夹 临时文件夹 输出.deb 版本号
set -eu
image=$1 root=$2 out=$3 version=$4
here=$(cd "$(dirname "$0")" && pwd)
id=io.github.chenfyuan.yuanque
case "$root" in */deb/root) rm -rf "$root" ;; *) echo "不认识的临时文件夹：$root" >&2; exit 1 ;; esac
umask 022
mkdir -p "$root/DEBIAN" "$root/opt" "$root/usr/bin" "$root/usr/share/applications" "$root/usr/share/icons/hicolor/scalable/apps" "$root/usr/share/doc/yuanque"
cp -R "$image" "$root/opt/yuanque"
ln -s /opt/yuanque/bin/yuanque "$root/usr/bin/yuanque"
cp "$here/$id.desktop" "$root/usr/share/applications/"
cp "$here/icons/icon.svg" "$root/usr/share/icons/hicolor/scalable/apps/$id.svg"
for size in 48 64 128 256 512; do
  mkdir -p "$root/usr/share/icons/hicolor/${size}x$size/apps"
  cp "$here/icons/$size.png" "$root/usr/share/icons/hicolor/${size}x$size/apps/$id.png"
done
# 要哪些系统库，看程序自己用到了什么。不放声音，它的库在新旧系统上名字不一样，我们也用不着
rm -f "$root/opt/yuanque/lib/runtime/lib/libjsound.so"
work=$(mktemp -d)
mkdir "$work/debian"; : > "$work/debian/control"
depends=$(cd "$work" && find "$root/opt/yuanque" -type f \( -name '*.so' -o -path '*/bin/*' \) -print0 |
  xargs -0 dpkg-shlibdeps -O --ignore-missing-info "-l$root/opt/yuanque/lib" "-l$root/opt/yuanque/lib/runtime/lib" "-l$root/opt/yuanque/lib/runtime/lib/server" 2> "$work/log") || { cat "$work/log" >&2; exit 1; }
rm -r "$work"
install -m 755 "$here/preinst" "$root/DEBIAN/preinst"
cat > "$root/DEBIAN/control" <<END
Package: yuanque
Version: $version
Architecture: amd64
Section: utils
Priority: optional
Maintainer: Yuanque <yuanque@localhost>
Homepage: https://github.com/Chenfyuan/yuliang
Installed-Size: $(du -sk "$root/opt" "$root/usr" | awk '{ n += $1 } END { print n }')
Depends: ${depends#shlibs:Depends=}
Recommends: libsecret-tools, xdg-utils
Conflicts: yuliang
Replaces: yuliang
Description: See how long the quota of your AI coding tools will last
 Yuanque watches the limits of Claude Code, Codex, Grok, GitHub Copilot, Kiro
 and others, tells you which one to use next, and warns you before you run out.
END
chmod -R u+rwX,go+rX,go-w "$root"
dpkg-deb --build --root-owner-group -Zxz "$root" "$out"
