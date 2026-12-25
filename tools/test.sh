#!/bin/sh
# Minis News — единая точка запуска тестов (контракт общей системы тестирования).
#
# Запуск: из корня репозитория, без аргументов:   sh tools/test.sh
#
# Что делает:
#   1) на Mac (uname = Darwin) — гоняет тесты в текущем каталоге;
#   2) на любой другой машине (Linux / debian-home / песочница) — синхронизирует
#      рабочее дерево в ~/projects/minisnews на Mac (rsync + ssh-алиас mac)
#      и запускает этот же скрипт там по ssh; вывод и код возврата — с Mac;
#   3) считает итоги по XML-отчётам app/build/test-results/testDebugUnitTest/*.xml
#      и по tools/known-failures.txt (известные падения переходят из fail в xfail).
#
# Коды возврата:
#   0 — падений нет (fail=0, с учётом known-failures);
#   1 — есть падения;
#   2 — инфраструктурная ошибка (нет ssh/каталога/gradle/JDK, сборка не дошла до тестов);
#   3 — тестов нет (total=0).
#
# Последняя строка вывода — сводка:
#   TESTS project=minisnews host=mac ok=74 fail=0 xfail=0 skip=0 total=74 rc=0 dur=41s version=0.1.0 apk=sha256:...
#
# Необязательные переменные окружения:
#   MINISNEWS_REMOTE  ssh-алиас машины, где реально идут тесты (по умолчанию host из build-kit.conf)
#   JAVA_HOME, ANDROID_HOME  JDK 21 и Android SDK (по умолчанию ~/tools/jdk-21/Contents/Home и ~/tools/android-sdk)

set -u

ROOT=$(cd "$(dirname "$0")/.." 2>/dev/null && pwd)
CONF="$ROOT/build-kit.conf"

# conf_get <ключ> <значение по умолчанию> — читает key=value из build-kit.conf
conf_get() {
  _key=$1
  _def=$2
  _val=""
  if [ -f "$CONF" ]; then
    _val=$(sed -n "s/^[[:space:]]*${_key}[[:space:]]*=[[:space:]]*//p" "$CONF" \
      | head -n 1 | sed 's/[[:space:]]*#.*$//; s/[[:space:]]*$//')
  fi
  if [ -n "${_val:-}" ]; then
    printf '%s' "$_val"
  else
    printf '%s' "$_def"
  fi
}

# name/host берём из build-kit.conf (или значений по умолчанию) ещё до проверки корня,
# чтобы итоговая строка и в аварийной ветке была с настоящими project/host.
NAME=$(conf_get name minisnews)
REMOTE=$(conf_get host mac)
[ -n "${MINISNEWS_REMOTE:-}" ] && REMOTE="$MINISNEWS_REMOTE"

if [ -z "${ROOT:-}" ] || [ ! -f "$ROOT/gradlew" ]; then
  echo "не найден корень репозитория (нет gradlew рядом с tools/test.sh)"
  printf 'TESTS project=%s host=%s ok=0 fail=0 xfail=0 skip=0 total=0 rc=2 dur=0s version=- apk=-\n' \
    "$NAME" "$REMOTE"
  exit 2
fi
cd "$ROOT" || exit 2

WORKDIR=$(conf_get workdir '~/projects/minisnews')
ARTIFACT=$(conf_get artifact app/build/outputs/apk/debug/app-debug.apk)

RES_DIR="app/build/test-results/testDebugUnitTest"
KF_FILE="$ROOT/tools/known-failures.txt"
[ -f "$KF_FILE" ] || KF_FILE=""

# versionName из app/build.gradle.kts
VERSION=$(sed -n 's/.*versionName[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p' app/build.gradle.kts 2>/dev/null | head -n 1)
[ -n "${VERSION:-}" ] || VERSION="-"

START_TS=$(date +%s)
HOST_TAG="mac"

# sha256_of <файл> → "sha256:<hex>" или "-"
sha256_of() {
  [ -f "$1" ] || { printf '%s' "-"; return 0; }
  _h=""
  if command -v sha256sum >/dev/null 2>&1; then
    _h=$(sha256sum "$1" 2>/dev/null | awk '{print $1}')
  elif command -v shasum >/dev/null 2>&1; then
    _h=$(shasum -a 256 "$1" 2>/dev/null | awk '{print $1}')
  fi
  if [ -n "${_h:-}" ]; then
    printf 'sha256:%s' "$_h"
  else
    printf '%s' "-"
  fi
}

# summary <rc> <ok> <fail> <xfail> <skip> <total> <apk> — печатает итоговую строку и выходит
summary() {
  _rc=$1
  _ok=$2
  _fail=$3
  _xfail=$4
  _skip=$5
  _total=$6
  _apk=$7
  _now=$(date +%s)
  _dur=$(( _now - START_TS ))
  [ "$_dur" -ge 0 ] 2>/dev/null || _dur=0
  printf 'TESTS project=%s host=%s ok=%s fail=%s xfail=%s skip=%s total=%s rc=%s dur=%ss version=%s apk=%s\n' \
    "$NAME" "$HOST_TAG" "$_ok" "$_fail" "$_xfail" "$_skip" "$_total" "$_rc" "$_dur" "$VERSION" "$_apk"
  exit "$_rc"
}

run_local() {
  HOST_TAG="$REMOTE"
  APK_SHA=$(sha256_of "$ARTIFACT")

  if [ ! -x ./gradlew ]; then
    echo "инфраструктура: нет исполняемого ./gradlew в $ROOT"
    summary 2 0 0 0 0 0 "$APK_SHA"
  fi

  : "${JAVA_HOME:=$HOME/tools/jdk-21/Contents/Home}"
  : "${ANDROID_HOME:=$HOME/tools/android-sdk}"
  export JAVA_HOME ANDROID_HOME

  if [ ! -x "$JAVA_HOME/bin/java" ] && ! command -v java >/dev/null 2>&1; then
    echo "инфраструктура: нет JDK (JAVA_HOME=$JAVA_HOME, java не в PATH)"
    summary 2 0 0 0 0 0 "$APK_SHA"
  fi
  if [ ! -d "$ANDROID_HOME" ]; then
    echo "предупреждение: нет каталога ANDROID_HOME=$ANDROID_HOME"
  fi

  rm -rf "$RES_DIR"

  echo "== $ROOT: ./gradlew :app:testDebugUnitTest --rerun-tasks"
  # --rerun-tasks: без него Gradle отдаёт :app:testDebugUnitTest FROM-CACHE и dur врёт.
  ./gradlew :app:testDebugUnitTest --rerun-tasks --console=plain
  GRC=$?

  set -- "$RES_DIR"/*.xml
  if [ ! -f "$1" ]; then
    if [ "$GRC" -ne 0 ]; then
      echo "инфраструктура: сборка не дошла до тестов (gradle rc=$GRC), XML-отчётов нет"
      summary 2 0 0 0 0 0 "$APK_SHA"
    fi
    echo "XML-отчётов нет: тестов не найдено"
    summary 3 0 0 0 0 0 "$APK_SHA"
  fi

  COUNTS=$(awk -v KF="$KF_FILE" '
    function attr(line, name,   s) {
      if (!match(line, name "=\"[^\"]*\"")) return ""
      s = substr(line, RSTART, RLENGTH)
      sub(/^[^"]*"/, "", s)
      sub(/"$/, "", s)
      return s
    }
    function kf_match(e, cls, tst,   p, cspec, tspec, scls, full, sfull) {
      scls = cls
      sub(/^.*\./, "", scls)
      full = cls "." tst
      sfull = scls "." tst
      if (e == full || e == sfull) return 1
      if (e == cls || e == scls) return 1
      p = index(e, "#")
      if (p > 0) {
        cspec = substr(e, 1, p - 1)
        tspec = substr(e, p + 1)
        if ((cspec == cls || cspec == scls) && tspec == tst) return 1
      }
      return 0
    }
    function finish_case(   k) {
      if (!in_case) return
      if (cur_bad) {
        for (k = 1; k <= nk; k++) {
          if (kf_match(kf[k], cur_class, cur_name)) { xfail++; break }
        }
      }
      in_case = 0
      cur_bad = 0
    }
    BEGIN {
      tests = 0; failures = 0; errors = 0; skipped = 0; xfail = 0
      nk = 0; in_case = 0; cur_bad = 0
      if (KF != "") {
        while ((getline l < KF) > 0) {
          sub(/#.*/, "", l)
          gsub(/^[ \t\r]+/, "", l)
          gsub(/[ \t\r]+$/, "", l)
          if (l != "") { nk++; kf[nk] = l }
        }
        close(KF)
      }
    }
    /^[ \t]*<testsuite[ \t]/ {
      v = attr($0, "tests");    if (v != "") tests += v
      v = attr($0, "failures"); if (v != "") failures += v
      v = attr($0, "errors");   if (v != "") errors += v
      v = attr($0, "skipped");  if (v != "") skipped += v
    }
    /<testcase / {
      finish_case()
      cur_class = attr($0, "classname")
      cur_name = attr($0, "name")
      cur_bad = 0
      if ($0 ~ /\/>[ \t\r]*$/) {
        in_case = 0
      } else {
        in_case = 1
        if ($0 ~ /<(failure|error)/) cur_bad = 1
      }
      next
    }
    {
      if (in_case) {
        if ($0 ~ /<(failure|error)/) cur_bad = 1
        if ($0 ~ /<\/testcase>/) finish_case()
      }
    }
    END {
      finish_case()
      printf "%d %d %d %d %d\n", tests, failures, errors, skipped, xfail
    }
  ' "$@")

  set -- $COUNTS
  TOTAL=$1
  FAILS=$2
  ERRS=$3
  SKIPS=$4
  XFAIL=$5

  FAILTOT=$(( FAILS + ERRS ))
  if [ "$XFAIL" -gt "$FAILTOT" ]; then XFAIL=$FAILTOT; fi
  FAIL=$(( FAILTOT - XFAIL ))
  OK=$(( TOTAL - FAILTOT - SKIPS ))
  if [ "$OK" -lt 0 ]; then OK=0; fi

  if [ "$TOTAL" -eq 0 ]; then
    RC=3
  elif [ "$FAIL" -gt 0 ]; then
    RC=1
  else
    RC=0
  fi

  summary "$RC" "$OK" "$FAIL" "$XFAIL" "$SKIPS" "$TOTAL" "$APK_SHA"
}

run_remote() {
  HOST_TAG="$REMOTE"
  if ! command -v ssh >/dev/null 2>&1; then
    echo "инфраструктура: нет ssh"
    summary 2 0 0 0 0 0 "-"
  fi
  if ! command -v rsync >/dev/null 2>&1; then
    echo "инфраструктура: нет rsync"
    summary 2 0 0 0 0 0 "-"
  fi

  echo "== синхронизация $ROOT → $REMOTE:$WORKDIR"
  # --delete: рабочее дерево на Mac — копия репозитория; build/, .gradle/, .kotlin/,
  # local.properties, artifacts/, logs/, .git/, secrets.properties исключены и не удаляются.
  rsync -a --delete \
    --exclude 'build/' \
    --exclude '.gradle/' \
    --exclude '.kotlin/' \
    --exclude 'local.properties' \
    --exclude 'secrets.properties' \
    --exclude 'artifacts/' \
    --exclude 'logs/' \
    --exclude '.git/' \
    -e ssh ./ "$REMOTE:$WORKDIR/"
  RRC=$?
  if [ "$RRC" -ne 0 ]; then
    echo "инфраструктура: rsync не прошёл (rc=$RRC)"
    summary 2 0 0 0 0 0 "-"
  fi

  echo "== тесты на $REMOTE:$WORKDIR"
  ssh "$REMOTE" "cd $WORKDIR && sh tools/test.sh"
  SRC=$?
  case "$SRC" in
    0|1|2|3) exit "$SRC" ;;
    *)
      echo "инфраструктура: ssh $REMOTE не выполнил тесты (rc=$SRC)"
      summary 2 0 0 0 0 0 "-"
      ;;
  esac
}

UNAME_S=$(uname -s 2>/dev/null || echo unknown)
if [ "$UNAME_S" = "Darwin" ]; then
  run_local
else
  run_remote
fi
