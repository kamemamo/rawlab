#!/bin/bash
# Google Play に出すための署名の鍵を作る。1 回だけ、自分で実行する。
# 鍵とパスワードは ~/.rawlab-signing に置く(リポジトリには入らない)。
set -euo pipefail
folder="$HOME/.rawlab-signing"
key="$folder/rawlab-upload.jks"
keytool="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}/bin/keytool"

if [ -e "$key" ]; then
    echo "鍵はもうあります: $key"
    echo "作り直すと更新を出せなくなることがあるので、何もしませんでした。"
    exit 1
fi

echo "鍵のパスワードを決めてください(8 文字以上。半角の英数字と - _ . だけ)。入力しても画面には出ません。"
read -rsp "パスワード: " password; echo
read -rsp "もう一度: " again; echo
if [ "$password" != "$again" ]; then echo "2 回の入力が違います。もう一度実行してください。"; exit 1; fi
if [[ ! "$password" =~ ^[A-Za-z0-9._-]{8,}$ ]]; then echo "使えない文字があるか、短すぎます。もう一度実行してください。"; exit 1; fi

umask 077
mkdir -p "$folder"
# パスワードは、ほかの人に見えるコマンドの引数ではなく、環境変数で渡す
RAWLAB_PASSWORD="$password" "$keytool" -genkeypair -keystore "$key" -storetype PKCS12 -alias upload \
    -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=RawLab" -storepass:env RAWLAB_PASSWORD
printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=upload\n' "$key" "$password" > "$folder/keystore.properties"

echo
echo "できました: $folder"
echo "このフォルダを、USB メモリーなど別の場所にも写しておいてください。"
