# Watch-Android
SolarWatch Android Native Development

ネイティブセンサー検証版 0.1.0-dev。Watch Web v0.1.1 (a222e094ca1ef828fc57fdb265f175ce5cbbb855) は参照のみ。既存Web保存データ・公開アプリは変更しない。Androidの保存は独立した領域。実測CSVや位置情報はリポジトリに入れない。

JDK 17 / Gradle 8.9 / SDK 35 / AGP 8.7.3 / Kotlin 2.0.21。Android Studioで開くか gradle :app:assembleDebug を実行。Gradle wrapperは未同梱。GitHub Actionsでdebug APKを検証・生成する構成。Google Playへの公開は行わない。

センサー取得開始、各センサーの初回イベント・精度・磁場強度・姿勢・安定判定を確認。10秒診断記録、キャンセル、明示保存、履歴、個別CSV出力。非搭載センサーは表示。GPS・カメラ不要。磁北方位・相対方位は真北と区別する。診断用安定判定であり測定精度を保証しない。

時刻推定コアの移植は別ファイルに用意するが、実測との結合、カメラ、GPS、WMM、Web CSV同期形式、磁気バイアス、全測定モード・共有等は未達。実機・Web版機能同等性は未確認。詳細は docs/PARITY.md。

端末にインストールして起動する前に、CIの結果を確認する。