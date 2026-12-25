# 開発・解析

## プロジェクト

開発フォルダは `~/Documents/OneUIMods/SimejiClean`。v0.2.0以降のパッケージは他のOneUI Modsアプリと共通の名前空間を使う `net.ryuya_dev.simejiclean` です。

JDK 27、Android SDK 37.2、Gradle Wrapperを使用します。

```sh
./gradlew :app:assembleRelease :app:testDebugUnitTest :app:lintRelease
```

鍵のない通常のビルド・CIは未署名release APKを作ります。公開するAPKはdebug版ではなく、リポジトリ外の専用鍵で署名します。

```sh
SIMEJI_CLEAN_SIGNING_PROPERTIES=/absolute/path/to/private-signing.properties \
  ./gradlew :app:assembleRelease :app:testDebugUnitTest :app:lintRelease
```

propertiesには`storeFile`、`storePassword`、`keyAlias`、`keyPassword`を指定します。鍵・設定ファイル・端末APK・逆コンパイル結果・画面・私用ログはGitへ追加しません。依存関係とライセンス一覧が一致しなければビルドを停止します。

## 解析した経路

Simeji 23.6.1で、白いPR一覧は`jp.baidu.simeji.ad.sug.pop.SugPopup`。`layout_sug_view_container`から白い`ListView`とスライド操作部を作り、アプリの`SimejiPopupWindow`でキーボードの上に表示します。通常の変換候補とは別です。

`PopupManager.popupNext(IPopup)`はUIイベントへ渡し、`EventManager.popup(IPopup)`は`PopupManager.checkPopup(IPopup)`の戻り値を評価します。実APKのFLAG_CANCELは3で、その場合は表示・遅延・置き換えを行いません。対象のポップアップかつ現在のEditorInfo.packageNameが`com.android.vending`のときだけ、その標準の拒否値を返します。別のポップアップや入力先には元の判定を使います。

## 動的検索

- IME実装はマニフェストの`BIND_INPUT_METHOD`サービスから取得し、実際の入力サービスのプロセスだけで導入します。複数ある場合は現在選択中のIMEコンポーネントで絞り、一意にならなければ停止します。
- `layout_sug_view_container`のリソースIDをその版のResourcesから取得します。数値を固定しません。
- DEXから、当該レイアウトをinflateし、`showAtLocation(View,int,int,int)`を呼び、ListViewを保持するポップアップを検索します。
- そのポップアップのインターフェース、Stackを持つ管理クラス、整数の判定メソッド、`mPopups empty.`と`priority FLAG_CANCEL.`の目印を組み合わせます。
- nativeのキャンセル定数、クラス指定の終了処理、単一インスタンスの取得処理も型と実際の呼び出しから特定します。
- 判定メソッドの直接の呼び出し元をDEXで列挙し、実メソッドをdeoptimizeします。候補重複・呼び出し元なし・過大な候補集合は拒否します。
- 元のクラス名、メソッド名、フィールド名は検出結果です。固定名の失敗後に似たビューを一律に隠す処理はありません。
- baseとDEXを含むsplit APKが対象。APKの場所・サイズ・更新時刻・DEXエントリCRC／サイズ・リソースID・スキーマからキャッシュキーを作ります。ZIPの列挙とキャッシュ検証は探索スレッドで行い、キーが変われば同じZIPから再検索します。検索広告とキャンペーンの呼び出し元は一度の命令走査で集め、キャッシュから戻す場合もreflectionの構造を照合します。

`DexPopupDiscovery`はAndroidに依存しない解析器、`PopupDiscovery`は端末Resources・キャッシュ・reflectionとの接続です。`tools/InspectApk.java`で手元のAPKをオフライン検査できます。Samsung/Simejiの逆コンパイル結果そのものは含みません。

## 設定と安全性

設定Providerはモジュール自身かSimejiのUIDだけが利用できます。入力文字列・InputConnection・候補文字列を取得せず、入力先のパッケージ名だけを参照します。Vectorの設定変更リスナーを優先し、Providerに切り替える場合はContentObserverを登録してから設定を取得します。入力開始時はキャッシュを使い、設定未取得時やVector再接続が必要な場合のみバックグラウンドで再試行します。

新規インストール直後などにProviderを取得できない場合は広告を隠さず、実際の入力開始イベントで再試行します。フック失敗時は状態を表示し、標準の入力処理を続行します。状態報告は最新の一件にまとめて別スレッドから送信し、端末の起動時刻、versionCode、src/main・ビルドスクリプト・版情報から計算したBUILD_TOKENを画面側で照合します。

クラッシュ保護は同じ起動・同じ設定世代・2分未満の前回プロセスについて、フックの初期化・稼働状態とAndroidの終了理由・プロセス名・PID・終了時刻・重要度を照合します。候補なしや登録失敗などの処理済みエラーはロールバック後に未完了試行を解消します。Java/nativeクラッシュ3回で保護を保持し、設定の解除世代が更新されるまで継続します。強制終了・古いPID・再起動後の記録を新しいクラッシュに数えません。実際の端末で連続クラッシュを強制発生させる試験はしていません。

```sh
adb logcat -s SimejiClean:I '*:S'
```

ログは`DISCOVERY_FOUND`、`DISCOVERY_CACHE_HIT`、`READY`、`STATE blocked/off/ready`、`CONFIG_UNAVAILABLE`、`DISCOVERY_STOP`などで確認します。

[Build environment / ビルド環境](build-environment.md)
