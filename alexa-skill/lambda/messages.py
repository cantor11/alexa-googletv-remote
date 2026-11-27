"""Textos de respuesta bilingues (es / en) para la Alexa Skill."""

from typing import Any, Dict, Optional


MESSAGES: Dict[str, Dict[str, str]] = {
    "es": {
        "launch": "Control tele listo. Dime qué quieres hacer, por ejemplo subir el volumen, abrir YouTube o apagar la tele.",
        "reprompt": "¿Qué otro comando quieres enviar a la tele?",
        "help": (
            "Puedes decir: sube el volumen, baja el volumen cinco puntos, pon el volumen al treinta, "
            "silencia la tele, pausa, siguiente, abre Netflix, busca música en YouTube, "
            "ve al inicio, apaga la tele o cómo está la tele."
        ),
        "goodbye": "Listo, hasta luego.",
        "fallback": "No entendí ese comando para la tele. Prueba con subir el volumen, pausar, abrir YouTube o apagar la tele.",
        "error_config": "Faltan las credenciales del broker MQTT en la configuración de la skill.",
        "error_mqtt": "No pude conectar con el servidor de control del televisor. Inténtalo de nuevo en un momento.",
        "error_generic": "Ocurrió un error al procesar tu solicitud para el televisor.",
        "volume_up": "Subiendo el volumen.",
        "volume_up_steps": "Subiendo el volumen {step} puntos.",
        "volume_down": "Bajando el volumen.",
        "volume_down_steps": "Bajando el volumen {step} puntos.",
        "volume_set": "Volumen ajustado al {percent} por ciento.",
        "volume_set_missing": "Dime a qué porcentaje quieres ajustar el volumen, entre cero y cien.",
        "mute": "Televisor silenciado.",
        "unmute": "Sonido restaurado.",
        "power_off": "Apagando la pantalla del televisor.",
        "power_dialog": "Abriendo el menú de apagado.",
        "media_play_pause": "Listo.",
        "media_play": "Reproduciendo.",
        "media_pause": "En pausa.",
        "media_next": "Siguiente.",
        "media_previous": "Anterior.",
        "media_fast_forward": "Adelantando.",
        "media_rewind": "Retrocediendo.",
        "go_home": "Yendo al inicio.",
        "go_back": "Volviendo atrás.",
        "open_recents": "Mostrando aplicaciones recientes.",
        "open_app": "Abriendo {app_label}.",
        "open_app_missing": "Dime qué aplicación quieres abrir, por ejemplo YouTube o Netflix.",
        "search_youtube": "Buscando {query} en YouTube.",
        "search_youtube_missing": "Dime qué quieres buscar en YouTube.",
        "status_online": "La tele está conectada. El volumen está al {volume_pct} por ciento{muted_suffix}.",
        "status_online_no_vol": "La tele está conectada y lista para recibir comandos.",
        "status_muted_suffix": " y está en silencio",
        "status_offline": "La tele aparece apagada o sin conexión al servidor.",
        "status_unknown": "Todavía no hay estado reportado por el televisor. Verifica que la aplicación esté activa.",
    },
    "en": {
        "launch": "TV remote ready. Tell me what to do, like turn up the volume, open YouTube, or turn off the TV.",
        "reprompt": "What else would you like to do on the TV?",
        "help": (
            "You can say: turn up the volume, volume down five, set volume to thirty, "
            "mute the TV, pause, next, open Netflix, search music on YouTube, "
            "go home, turn off the TV, or check TV status."
        ),
        "goodbye": "Okay, goodbye.",
        "fallback": "I didn't catch that TV command. Try volume up, pause, open YouTube, or turn off the TV.",
        "error_config": "MQTT broker credentials are not configured in the skill yet.",
        "error_mqtt": "I couldn't reach the TV control broker. Please try again in a moment.",
        "error_generic": "Something went wrong while sending the TV command.",
        "volume_up": "Turning the volume up.",
        "volume_up_steps": "Turning the volume up by {step}.",
        "volume_down": "Turning the volume down.",
        "volume_down_steps": "Turning the volume down by {step}.",
        "volume_set": "Setting volume to {percent} percent.",
        "volume_set_missing": "Tell me what volume percentage you want, from zero to one hundred.",
        "mute": "TV muted.",
        "unmute": "TV unmuted.",
        "power_off": "Putting the TV to sleep.",
        "power_dialog": "Opening the power menu.",
        "media_play_pause": "Done.",
        "media_play": "Playing.",
        "media_pause": "Paused.",
        "media_next": "Skipping to next.",
        "media_previous": "Going to previous.",
        "media_fast_forward": "Fast forwarding.",
        "media_rewind": "Rewinding.",
        "go_home": "Going home.",
        "go_back": "Going back.",
        "open_recents": "Opening recent apps.",
        "open_app": "Opening {app_label}.",
        "open_app_missing": "Tell me which app to open, like YouTube or Netflix.",
        "search_youtube": "Searching YouTube for {query}.",
        "search_youtube_missing": "Tell me what to search on YouTube.",
        "status_online": "The TV is online. Volume is at {volume_pct} percent{muted_suffix}.",
        "status_online_no_vol": "The TV is online and ready for commands.",
        "status_muted_suffix": " and muted",
        "status_offline": "The TV appears to be off or disconnected from the broker.",
        "status_unknown": "No status has been reported by the TV yet. Make sure the TV app is running.",
    },
}


def resolve_lang(locale: Optional[str]) -> str:
    if locale and locale.lower().startswith("en"):
        return "en"
    return "es"


def t(locale: Optional[str], key: str, **kwargs: Any) -> str:
    lang = resolve_lang(locale)
    template = MESSAGES[lang][key]
    return template.format(**kwargs) if kwargs else template
