#!/bin/sh

##############################################################################
#
# Gradle start up script with wrapper bootstrap for POSIX environments.
#
##############################################################################

app_path=$0
while APP_HOME=${app_path%"${app_path##*/}"}     [ -h "$app_path" ]
do
    ls=$( ls -ld "$app_path" )
    link=${ls#*' -> '}
    case $link in
      /*) app_path=$link ;;
      *) app_path=$APP_HOME$link ;;
    esac
done
APP_BASE_NAME=${0##*/}
APP_HOME=$( cd -P "${APP_HOME:-./}" > /dev/null && printf '%s' "$PWD" ) || exit

WRAPPER_JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"
WRAPPER_URL="https://raw.githubusercontent.com/gradle/gradle/v8.11.1/gradle/wrapper/gradle-wrapper.jar"

if [ ! -f "$WRAPPER_JAR" ]; then
    echo "Downloading Gradle wrapper JAR..."
    mkdir -p "$APP_HOME/gradle/wrapper" || exit 1

    download_ok=false
    if command -v curl >/dev/null 2>&1; then
        if curl -fsSL --retry 3 "$WRAPPER_URL" -o "$WRAPPER_JAR"; then
            download_ok=true
        fi
    elif command -v wget >/dev/null 2>&1; then
        if wget -q "$WRAPPER_URL" -O "$WRAPPER_JAR"; then
            download_ok=true
        fi
    fi

    if [ "$download_ok" != "true" ] || [ ! -f "$WRAPPER_JAR" ]; then
        echo "ERROR: Failed to download gradle-wrapper.jar. Please ensure curl or wget is available." >&2
        rm -f "$WRAPPER_JAR"
        exit 1
    fi
fi

CLASSPATH=$WRAPPER_JAR

if [ -n "$JAVA_HOME" ] ; then
    if [ -x "$JAVA_HOME/jre/sh/java" ] ; then
        JAVACMD=$JAVA_HOME/jre/sh/java
    else
        JAVACMD=$JAVA_HOME/bin/java
    fi
    if [ ! -x "$JAVACMD" ] ; then
        echo "ERROR: JAVA_HOME is set to an invalid directory: $JAVA_HOME" >&2
        exit 1
    fi
else
    JAVACMD=java
    if ! command -v java >/dev/null 2>&1 ; then
        echo "ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH." >&2
        exit 1
    fi
fi

DEFAULT_JVM_OPTS='-Dfile.encoding=UTF-8 "-Xmx64m" "-Xms64m"'

set --     "-Dorg.gradle.appname=$APP_BASE_NAME"     -classpath "$CLASSPATH"     org.gradle.wrapper.GradleWrapperMain     "$@"

if ! command -v xargs >/dev/null 2>&1; then
    echo "ERROR: xargs is not available" >&2
    exit 1
fi

eval "set -- $( printf '%s\n' "$DEFAULT_JVM_OPTS $JAVA_OPTS $GRADLE_OPTS" | xargs -n1 | sed 's~[^-[:alnum:]+,./:=@_]~\\&~g;' | tr '\n' ' ' )" '"$@"'

exec "$JAVACMD" "$@"
