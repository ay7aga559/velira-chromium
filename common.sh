git config --global user.name "Velira Build"
git config --global user.email "velira-build@users.noreply.github.com"
export GIT_AUTHOR_NAME="Velira Build"
export GIT_AUTHOR_EMAIL="velira-build@users.noreply.github.com"
export GIT_COMMITTER_NAME="Velira Build"
export GIT_COMMITTER_EMAIL="velira-build@users.noreply.github.com"

export SCRIPT_DIR=$(realpath $(dirname $0))

replace() {
    export org=$2 new=$3
    find $1 -type f -exec sed -i 's@'$org'@'$new'@g' {} \;
}

set_keys() {
    mkdir -p $SCRIPT_DIR/keys
    if [ -n "$LOCAL_TEST_JKS" ] && [ -n "$STORE_TEST_JKS" ]; then
        echo $LOCAL_TEST_JKS | base64 -d > $SCRIPT_DIR/keys/local.properties
        echo $STORE_TEST_JKS | base64 -d > $SCRIPT_DIR/keys/test.jks
    else
        # Velira Phase 0: ephemeral test signing when no secrets are set.
        # Later officially signed builds will not install over this build.
        PASS=$(openssl rand -hex 16)
        keytool -genkeypair -keystore $SCRIPT_DIR/keys/test.jks -alias velira-phase0 -keyalg RSA -keysize 2048 -validity 365 -storepass "$PASS" -keypass "$PASS" -dname "CN=Velira Phase 0"
        printf 'keyAlias=velira-phase0\nkeyPassword=%s\nstorePassword=%s\n' "$PASS" "$PASS" > $SCRIPT_DIR/keys/local.properties
    fi
    unset LOCAL_TEST_JKS
    unset STORE_TEST_JKS
}

sign_apk() {
    export apksigner=$(find $ANDROID_HOME/build-tools -name apksigner | sort | tail -n 1)
    source $SCRIPT_DIR/keys/local.properties
    $apksigner sign -verbose -ks $SCRIPT_DIR/keys/test.jks --ks-pass pass:$storePassword --key-pass pass:$keyPassword --ks-key-alias $keyAlias --out $2 $1 || exit 1
}

sign_aab() {
    source $SCRIPT_DIR/keys/local.properties
    jarsigner -verbose -sigalg SHA256withRSA -digestalg SHA-256 -keystore $SCRIPT_DIR/keys/test.jks -storepass $storePassword -keypass $keyPassword -signedjar $2 $1 $keyAlias || exit 1
}

version_lt() {
  [ "$1" != "$2" ] && [ "$(printf '%s\n%s\n' "$1" "$2" | sort -V | head -n1)" = "$1" ]
}
