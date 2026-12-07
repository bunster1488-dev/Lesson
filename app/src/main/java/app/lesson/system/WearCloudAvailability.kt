package app.lesson.system

import app.lesson.ui.Words

internal enum class WearCloudAvailability {
    NO_PROFILE, GLOBAL_OFF, BAND_OFF, NEW_CHATS_OFF, PROFILE_UNAVAILABLE, READY;

    fun bandHint(w: Words): String? = when (this) {
        NO_PROFILE -> w.t("Save an AI provider and model on the phone.", "Сохраните провайдера ИИ и модель на телефоне.", "Salvează un furnizor IA și un model pe telefon.")
        GLOBAL_OFF -> w.t("On your phone, open LessWear and turn on cloud AI.", "На телефоне откройте LessWear и включите облачный ИИ.", "Deschide LessWear pe telefon și activează IA în cloud.")
        BAND_OFF -> w.t("On your phone, open LessWear and allow cloud AI from the band.", "В настройках LessWear разрешите облачный ИИ с браслета.", "În setările LessWear, permite IA în cloud de pe brățară.")
        NEW_CHATS_OFF -> w.t("In LessWear settings, allow cloud AI in new band chats.", "В настройках LessWear разрешите облако в новых чатах.", "În setările LessWear, permite IA în cloud în chaturile noi.")
        PROFILE_UNAVAILABLE -> w.t("Saved provider unavailable. Check its model and API settings on your phone.", "Сохранённый провайдер недоступен. Проверьте модель и API на телефоне.", "Furnizorul salvat nu e disponibil. Verifică modelul și setările API pe telefon.")
        READY -> null
    }

    companion object {
        fun resolve(
            saved: Boolean, global: Boolean, band: Boolean, newChats: Boolean, models: Boolean,
        ): WearCloudAvailability = when {
            !saved -> NO_PROFILE
            !global -> GLOBAL_OFF
            !band -> BAND_OFF
            !newChats -> NEW_CHATS_OFF
            !models -> PROFILE_UNAVAILABLE
            else -> READY
        }
    }
}
