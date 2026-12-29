package net.ryuya_dev.simejiclean

/** 強制停止前に Simeji が選択されていた場合だけ、同じキーボードに戻す。 */
internal object ReloadCommand {
    const val SCRIPT =
        "simeji_clean_ime=$(settings get secure default_input_method) || exit $?; " +
            "am force-stop --user current ${ConfigProvider.HOST} || exit $?; " +
            "case \"\$simeji_clean_ime\" in ${ConfigProvider.HOST}/*) ime set \"\$simeji_clean_ime\";; esac"
}
