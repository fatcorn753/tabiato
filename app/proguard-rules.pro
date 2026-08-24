# Room と Google Maps SDK は自前で必要な保持ルールを同梱しているので、
# ここに追記しなくても release ビルドは通る。
# 個別に足す必要が出たときのための置き場として用意しておく。

# 位置情報の不具合を実機で追うとき、行番号が無いと原因にたどり着けない。
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
