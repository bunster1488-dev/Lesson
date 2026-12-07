package app.lesson.diary

import android.os.SystemClock
import app.lesson.ai.RemoteAiHttpException
import app.lesson.ui.Words

internal class VisionConfigurationException : Exception()

internal fun remainingVisionSeconds(deadlineMillis: Long): Long =
    secondsRoundedUp((deadlineMillis - SystemClock.elapsedRealtime()).coerceAtLeast(0L))

private fun secondsRoundedUp(millis: Long): Long =
    millis / 1000L + if (millis % 1000L != 0L) 1L else 0L

internal fun visionWait(w: Words, millis: Long): String {
    val seconds = secondsRoundedUp(millis)
    return w.t(
        "The provider is limiting requests. Retrying once in $seconds s.",
        "Провайдер ограничил запросы. Повторим один раз через $seconds с.",
        "Furnizorul limitează cererile. Reîncercăm o singură dată peste $seconds s.",
    )
}

internal fun describeVisionError(w: Words, error: Exception): String {
    if (error is RemoteAiHttpException) {
        return when (error.visionLimit()) {
            VisionLimit.PROVIDER_BUSY -> w.t(
                "The service running this model is overloaded (429). Try again later.",
                "Сервис, который запускает эту модель, перегружен (429). Попробуйте позже.",
                "Serviciul care rulează modelul este supraîncărcat (429). Încearcă mai târziu.",
            )
            VisionLimit.REQUEST_RATE -> w.t(
                "The provider limited requests (429). Try again when the limit resets.",
                "Провайдер ограничил запросы (429). Попробуйте снова после сброса лимита.",
                "Furnizorul a limitat cererile (429). Încearcă după resetarea limitei.",
            )
            VisionLimit.DAILY_QUOTA -> w.t(
                "The daily quota is exhausted (429). Try again after the quota resets.",
                "Дневная квота исчерпана (429). Повторите после сброса квоты.",
                "Cota zilnică este epuizată (429). Încearcă după resetarea cotei.",
            )
            VisionLimit.CREDITS -> w.t(
                "The provider reports exhausted quota or insufficient credits (${error.status}). Check your account limits.",
                "Провайдер сообщает об исчерпанной квоте или нехватке кредитов (${error.status}). Проверьте лимиты аккаунта.",
                "Furnizorul raportează o cotă epuizată sau credite insuficiente (${error.status}). Verifică limitele contului.",
            )
            VisionLimit.IN_FLIGHT -> w.t(
                "The provider has too many active requests (402). Wait for them to finish.",
                "У провайдера слишком много активных запросов (402). Дождитесь их завершения.",
                "Furnizorul are prea multe cereri active (402). Așteaptă finalizarea lor.",
            )
            null -> when (error.status) {
                401 -> w.t("The provider rejected the API key (401).", "Провайдер отклонил API-ключ (401).", "Furnizorul a respins cheia API (401).")
                403 -> w.t("The account is not allowed to use this model (403).", "У аккаунта нет доступа к этой модели (403).", "Contul nu are acces la acest model (403).")
                404 -> w.t("The Vision model or API address was not found (404).", "Модель Vision или адрес API не найдены (404).", "Modelul Vision sau adresa API nu au fost găsite (404).")
                400, 415, 422 -> w.t(
                    "The provider rejected the image request (${error.status}). Check that this model endpoint accepts images.",
                    "Провайдер отклонил запрос с изображением (${error.status}). Проверьте, что этот адрес модели принимает картинки.",
                    "Furnizorul a respins cererea cu imaginea (${error.status}). Verifică dacă adresa modelului acceptă imagini.",
                )
                else -> w.t("The Vision provider returned an error (${error.status}).", "Сервис Vision вернул ошибку (${error.status}).", "Serviciul Vision a returnat o eroare (${error.status}).")
            }
        }
    }
    if (error is VisionImageException) return when (error.issue) {
        VisionImageIssue.NO_TEXT -> w.t("No text found on the photo.", "На снимке не найден текст.", "Nu s-a găsit text în fotografie.")
        VisionImageIssue.DIARY_FORMAT -> w.t(
            "The model returned a response Lesson could not turn into diary entries.",
            "Модель вернула ответ, из которого Lesson не смог собрать записи дневника.",
            "Răspunsul modelului nu a putut fi prelucrat în înregistrări de agendă.",
        )
        VisionImageIssue.TEST_CODE -> w.t(
            "The model responded but could not read the code in the test image.",
            "Модель ответила, но не прочитала код на тестовой картинке.",
            "Modelul a răspuns, dar nu a citit codul din imaginea de test.",
        )
    }
    if (error is VisionConfigurationException || error is IllegalArgumentException || error is java.net.URISyntaxException) {
        return w.t(
            "Check the HTTPS address, Vision model ID, and API key before saving.",
            "Перед сохранением проверьте HTTPS-адрес, ID модели Vision и API-ключ.",
            "Verifică adresa HTTPS, ID-ul modelului Vision și cheia API înainte de salvare.",
        )
    }
    if (error is app.lesson.ai.RemoteAiResponseException) return if (error.truncated) w.t(
        "The Vision model reached its output limit. Try another model or a smaller crop.",
        "Модель Vision исчерпала лимит ответа. Попробуйте другую модель или уменьшите область снимка.",
        "Modelul Vision a atins limita de răspuns. Încearcă alt model sau decupează fotografia.",
    ) else w.t(
        "The Vision provider returned an empty or unreadable response. Try again or choose another model.",
        "Провайдер Vision вернул пустой или некорректный ответ. Повторите запрос или выберите другую модель.",
        "Furnizorul Vision a returnat un răspuns gol sau invalid. Încearcă din nou sau alege alt model.",
    )
    if (error is java.net.SocketTimeoutException) return w.t(
        "The Vision request timed out. Try again.", "Истекло время ожидания ответа Vision. Повторите запрос.", "Cererea Vision a expirat. Încearcă din nou.",
    )
    return w.t(
        "Could not complete the Vision request. Check the connection and try again.",
        "Не удалось завершить запрос Vision. Проверьте соединение и повторите.",
        "Cererea Vision nu a putut fi finalizată. Verifică conexiunea și încearcă din nou.",
    )
}
