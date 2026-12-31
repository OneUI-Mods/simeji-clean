# Simeji Clean

**日本語** | [English](README.en.md) | [한국어](docs/README.ko.md) | [简体中文](docs/README.zh-CN.md) | [繁體中文](docs/README.zh-TW.md) | [Русский](docs/README.ru.md) | [Português (Brasil)](docs/README.pt-BR.md) | [Bahasa Indonesia](docs/README.id.md) | [Türkçe](docs/README.tr.md) | [Español](docs/README.es.md)

Simeji Clean は、キーボードを開くと自動で表示される「変換調査ゲーム」などのキャンペーンと、Google Play ストアの検索欄で Simeji が表示する広告パネルを非表示にする Xposed モジュールです。

シークレット入力や仕事用プロファイルなどでは、変換を使いながら学習や履歴の記録を停止できます。通常のキー、スキン、変換候補のほか、自分で開く絵文字・スタンプ・顔文字のパネルもそのまま使えます。

Android 12 以降（`minSdk 31`）· Android 16 対象（`targetSdk 36`）· `arm64-v8a`

## 機能

- **広告・キャンペーンを非表示** のスイッチで切り替えます。設定は Vector に保存され、Simeji Clean を閉じていても Simeji に自動で適用されます。
- **シークレット・サブユーザーの学習を停止** — 既定でオン。広告設定とは独立して切り替えられます。学習を許可しない入力欄や、セキュリティフォルダ・仕事用などユーザー0以外のプロファイルでは、学習・履歴の記録・クラウド変換を停止します。端末内の変換は引き続き使えます。
- 状態カードのアイコンとメッセージで、準備完了、広告のブロック、フック未確認、非対応、クラッシュ保護の作動を確認できます。
- **Simeji を読み込み直す** ボタンは Simeji だけを再起動します。使用中のキーボードが Simeji なら再起動後も Simeji に戻り、別のキーボードなら選択を変えません。
- 全画面で Material 3 の配色を統一し、システムのライト／ダーク設定に従います。対応端末でアプリ内の **Material You** をオンにすると、壁紙の色に合わせたダイナミックカラーを適用します。オフ時や非対応端末では標準のブルーテーマを使います。
- フルスクリーンの **オープンソースライセンス** 画面（`LicensesActivity`）で、本アプリの MIT License と同梱・参照ライブラリのライセンス全文をまとめて閲覧できます。名前・ライセンス・ID で検索し、本文や帰属情報をコピーできます。

## 対応言語

アプリ UI と README は以下の **全 10 言語** に対応しています。

- 日本語、English、한국어、简体中文、繁體中文、Русский、Português (Brasil)、Bahasa Indonesia、Türkçe、Español

初期設定はシステムの言語に従います。Android 13 以降の OS 設定（**アプリごとの言語** / `localeConfig`）に対応しており、アプリ内から言語設定画面を開くこともできます。

## 必要な環境

- Android 12 以降（`minSdk 31`）の 64 ビット Arm 端末（`arm64-v8a`）。ターゲットは Android 16（`targetSdk 36`）です。
- modern libxposed API 102 に対応する Vector などの環境。legacy API 82 には対応していません。
- Simeji（`com.adamrocker.android.input.simeji`）。実機での解析元は 23.7（`versionCode 968`）です。[初期の実機確認記録](docs/testing.md)は 23.6.1（`versionCode 966`）のものです。

通常の未 root 端末に APK をインストールするだけでは動作しません。Simeji Clean が起動時に求める root 権限（`su`）は、読み込み直しボタン用です。許可しなくても設定とフックは使えます。

## 導入

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) または [GitHub Releases](https://github.com/OneUI-Mods/simeji-clean/releases) から署名済みのリリース APK をインストールし、**Simeji Clean を一度開きます**。
2. Vector で Simeji Clean を有効にし、スコープに **Simeji だけ** を追加します。Play ストア、SystemUI、Android システム、その他の入力先アプリは追加不要です。
3. Simeji を読み込み直し、Play ストアの検索欄を開きます。端末の再起動やソフト再起動は不要です。
4. Simeji Clean の状態カードを確認し、キーボード上に白い広告パネルが表示されないことを確かめます。

初回導入や更新の直後は、Simeji Clean を開くと、Simeji で動作中のモジュールに最新の状態を問い合わせます。状態の確認だけならキーボードを開く必要はありません。

## v0.2.0 からの移行

v0.2.1 以降のアプリ ID は、v0.1 系と同じ `net.ryuya_dev.simejiclean` です。v0.2.0 とは別アプリとしてインストールされるため、設定をやり直す必要があります。

1. Vector で v0.2.0（`dev.ryuya.simejiclean`）を無効にします。
2. 新しい APK をインストールして開き、Vector で新版を有効にして Simeji だけをスコープに設定します。
3. Simeji を読み込み直し、新版の動作を確認してから旧版をアンインストールします。

## 停止・復旧

両方の機能を停止するには、設定のスイッチを2つともオフにしてください。Vector でモジュールを無効にして Simeji を読み込み直す方法でも停止できます。システムパーティション、Simeji の APK、既存の広告設定は書き換えません。

クラッシュ保護（`StartupGuard`）は、前回の起動時刻とプロセス、終了理由、重要度を照合し、フックの初期化中や動作中に起きた Java／ネイティブクラッシュを判定します。対象のクラッシュが短時間に 3 回続くと、次の起動でフックを停止します。通常の強制終了や、クラッシュせずに処理を終えた非対応版の探索は数えません。OS 全体の起動ループを完全に防ぐ保証はありません。

Simeji Clean または Simeji を更新すると保護状態は自動でリセットされます。手動で再開するには、アプリで **クラッシュ保護を解除** をタップし、Simeji を読み込み直してください。

## 対応と制約・プライバシー

- **動的解析** — `PopupDiscovery` は dexlib2（`org.smali:dexlib2:2.5.2`）で Simeji の APK を解析し、レイアウト参照、型、処理の特徴、呼び出し関係からフック先を特定します。同じ APK ではキャッシュを使い、更新時に再解析します。
- **互換性** — 設定の初回取得とフックの登録が完了してから動作します。Simeji の更新で記号履歴やクラウド変換などのフック先を確認できない場合、その処理は標準動作のままです。
- **起動時の動作** — `ConfigStorage` の設定と状態、`PopupDiscovery` のキャッシュ、`StartupGuard` の保護状態は、再起動後の初回ロック解除前（Direct Boot）にも使えるデバイス暗号化（DE）ストレージに保存します。
- **対象プロセス** — フックは Simeji のキーボード（IME）本体のプロセスに限定し、非 IME の補助プロセスや対象外のパッケージからは即座にデタッチします。
- **プライバシー** — Play ストアの判定にはパッケージ名を、学習停止の判定には IME フラグとユーザー情報を使います。入力内容や候補は記録しません。対象のクラウド変換要求を止めますが、すべての通信を遮断する機能はありません。通信権限は不要です。

## 開発・ライセンス

**0.2.19** (`versionCode 27`) — キーボードを開くまで「フック未確認」のままになる不具合を修正しました。

リリース APK は ABI を `arm64-v8a` に限定し、R8 でコードとリソースを縮小します。`localeFilters` で対応する 10 言語（`en`、`ja`、`ko`、`b+zh+Hans`、`b+zh+Hant`、`ru`、`pt-rBR`、`in`、`tr`、`es`）だけを残し、不要なメタデータも除外します。これらの最適化で APK サイズと Simeji プロセス内の DEX メモリ使用量を抑えます。

本アプリは [MIT License](LICENSE) で公開しています。署名鍵と第三者の APK はリポジトリに含めていません。

[開発・解析](docs/development.md) · [ビルド環境](docs/build-environment.md) · [署名済みリリースの作成](docs/releasing.md)

## 開発を応援する

このプロジェクトが役に立ったら、[GitHub Sponsors](https://github.com/sponsors/ryuya0124) で開発を応援していただけるとうれしいです。

[![開発を応援する](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
