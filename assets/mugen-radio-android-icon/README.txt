無限ラジオ — Android アプリアイコン（案A・Midnight Navy）
=========================================================

■ 同梱物
play-store-icon-512.png      Google Play 登録用（512×512, 角丸なしフルブリード）
icon-1024.png                高解像度マスター（1024×1024）
preview-rounded-512.png      角丸プレビュー（参考表示用・アプリには不要）

mipmap-mdpi/    ic_launcher.png(48)  ic_launcher_round.png(48)   ← レガシー端末用
mipmap-hdpi/    ic_launcher.png(72)  ic_launcher_round.png(72)
mipmap-xhdpi/   ic_launcher.png(96)  ic_launcher_round.png(96)
mipmap-xxhdpi/  ic_launcher.png(144) ic_launcher_round.png(144)
mipmap-xxxhdpi/ ic_launcher.png(192) ic_launcher_round.png(192)

adaptive/
  ic_launcher_foreground.png   前景レイヤー（ラジオ＋∞・透過, 432×432）
  ic_launcher_background.png   背景レイヤー（夜空グラデ, 432×432）
  ic_launcher_monochrome.png   モノクロ（Android 13+ テーマアイコン, 白・透過）
  ic_launcher.xml              Adaptive Icon 定義（anydpi-v26 に配置）
  ic_launcher_background.xml   単色背景にする場合の代替（#0E1C3A）

■ 配置（Android Studio / res 配下）
res/mipmap-anydpi-v26/ic_launcher.xml          ← adaptive/ic_launcher.xml をコピー
res/mipmap-anydpi-v26/ic_launcher_round.xml    ← 同内容
res/drawable/ic_launcher_foreground.png        ← adaptive/ic_launcher_foreground.png
res/drawable/ic_launcher_background.png        ← adaptive/ic_launcher_background.png
res/drawable/ic_launcher_monochrome.png        ← adaptive/ic_launcher_monochrome.png
res/mipmap-mdpi … xxxhdpi/ic_launcher(.png/_round.png)  ← 各 mipmap フォルダのPNG

※ Image Asset Studio を使う場合は、前景に ic_launcher_foreground.png、
  背景に ic_launcher_background.png（または色 #0E1C3A）を指定すれば自動生成されます。
  前景の主要要素は中央セーフゾーン（72dp相当）に収めてあります。

■ カラー
背景グラデ : #2C5697 → #173763 → #0A1730（単色なら #0E1C3A）
本体        : #F6F2E7 → #E6DECC
アクセント  : #FFD692 → #F2A24F（∞・ダイヤルの灯り）
