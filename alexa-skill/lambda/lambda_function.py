"""Alexa-Hosted Skill (Python) para control remoto de Panasonic Google TV via MQTT."""

from __future__ import annotations

import logging
from typing import Any, Optional, Tuple

from ask_sdk_core.dispatch_components import AbstractExceptionHandler, AbstractRequestHandler
from ask_sdk_core.handler_input import HandlerInput
from ask_sdk_core.skill_builder import SkillBuilder
from ask_sdk_core.utils import get_slot, is_intent_name, is_request_type
from ask_sdk_model import Response

from messages import t
from mqtt_client import MqttBrokerError, MqttConfigError, fetch_tv_status, publish_command

logger = logging.getLogger(__name__)
logger.setLevel(logging.INFO)

DEFAULT_VOLUME_STEP = 3
MIN_VOLUME_STEP = 1
MAX_VOLUME_STEP = 15

APP_DISPLAY_NAMES = {
    "youtube": "YouTube",
    "netflix": "Netflix",
    "prime_video": "Prime Video",
    "disney_plus": "Disney Plus",
    "spotify": "Spotify",
    "max": "Max",
    "twitch": "Twitch",
    "plex": "Plex",
    "apple_tv": "Apple TV",
    "paramount_plus": "Paramount Plus",
    "crunchyroll": "Crunchyroll",
    "kodi": "Kodi",
    "smarttube": "SmartTube",
    "pluto_tv": "Pluto TV",
    "vix": "ViX",
    "mercado_play": "Mercado Play",
    "tubi": "Tubi",
    "stremio": "Stremio",
    "settings": "Ajustes",
}


def _locale(handler_input: HandlerInput) -> Optional[str]:
    req = handler_input.request_envelope.request
    return getattr(req, "locale", None)


def _should_keep_session(handler_input: HandlerInput) -> bool:
    session_attrs = handler_input.attributes_manager.session_attributes or {}
    return bool(session_attrs.get("keep_session", False))


def _build_response(
    handler_input: HandlerInput,
    speech: str,
    keep_session: Optional[bool] = None,
) -> Response:
    should_keep = _should_keep_session(handler_input) if keep_session is None else keep_session
    builder = handler_input.response_builder.speak(speech)
    if should_keep:
        builder.ask(t(_locale(handler_input), "reprompt"))
        builder.set_should_end_session(False)
    else:
        builder.set_should_end_session(True)
    return builder.response


def _get_raw_slot_value(handler_input: HandlerInput, slot_name: str) -> Optional[str]:
    slot = get_slot(handler_input, slot_name)
    if slot is None:
        return None
    raw = getattr(slot, "value", None)
    if raw is None:
        return None
    cleaned = str(raw).strip()
    return cleaned if cleaned else None


def _parse_int_slot(
    handler_input: HandlerInput,
    slot_name: str,
    min_val: int,
    max_val: int,
) -> Optional[int]:
    raw = _get_raw_slot_value(handler_input, slot_name)
    if raw is None:
        return None
    try:
        parsed = int(float(raw))
    except (TypeError, ValueError):
        return None
    return max(min_val, min(max_val, parsed))


def _extract_app_slot(handler_input: HandlerInput) -> Tuple[Optional[str], Optional[str]]:
    """Extrae (app_id, display_name) usando resolucion de entidad Alexa si existe."""
    slot = get_slot(handler_input, "app")
    if slot is None:
        return None, None

    resolutions = getattr(slot, "resolutions", None)
    per_auth = getattr(resolutions, "resolutions_per_authority", None) if resolutions else None
    if per_auth:
        for authority in per_auth:
            status = getattr(authority, "status", None)
            code = getattr(getattr(status, "code", None), "value", None) or str(
                getattr(status, "code", "")
            )
            values = getattr(authority, "values", None) or []
            if "ER_SUCCESS_MATCH" in str(code) and values:
                resolved_val = values[0].value
                app_id = (getattr(resolved_val, "id", None) or resolved_val.name).strip()
                label = APP_DISPLAY_NAMES.get(app_id, resolved_val.name)
                return app_id, label

    raw_value = getattr(slot, "value", None)
    if raw_value and str(raw_value).strip():
        cleaned = str(raw_value).strip()
        return cleaned.lower(), cleaned
    return None, None


def _dispatch_command(
    handler_input: HandlerInput,
    action: str,
    success_speech: str,
    keep_session: Optional[bool] = None,
    **params: Any,
) -> Response:
    loc = _locale(handler_input)
    try:
        publish_command(action, **params)
        return _build_response(handler_input, success_speech, keep_session=keep_session)
    except MqttConfigError:
        return _build_response(handler_input, t(loc, "error_config"), keep_session=False)
    except MqttBrokerError:
        return _build_response(handler_input, t(loc, "error_mqtt"), keep_session=keep_session)


class LaunchRequestHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_request_type("LaunchRequest")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        handler_input.attributes_manager.session_attributes["keep_session"] = True
        return _build_response(
            handler_input,
            t(_locale(handler_input), "launch"),
            keep_session=True,
        )


class SubirVolumenIntentHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name("SubirVolumenIntent")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        loc = _locale(handler_input)
        explicit_step = _parse_int_slot(
            handler_input, "cantidad", MIN_VOLUME_STEP, MAX_VOLUME_STEP
        )
        step = explicit_step if explicit_step is not None else DEFAULT_VOLUME_STEP
        speech = (
            t(loc, "volume_up_steps", step=step)
            if explicit_step is not None
            else t(loc, "volume_up")
        )
        return _dispatch_command(handler_input, "volume_up", speech, step=step)


class BajarVolumenIntentHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name("BajarVolumenIntent")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        loc = _locale(handler_input)
        explicit_step = _parse_int_slot(
            handler_input, "cantidad", MIN_VOLUME_STEP, MAX_VOLUME_STEP
        )
        step = explicit_step if explicit_step is not None else DEFAULT_VOLUME_STEP
        speech = (
            t(loc, "volume_down_steps", step=step)
            if explicit_step is not None
            else t(loc, "volume_down")
        )
        return _dispatch_command(handler_input, "volume_down", speech, step=step)


class FijarVolumenIntentHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name("FijarVolumenIntent")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        loc = _locale(handler_input)
        percent = _parse_int_slot(handler_input, "nivel", 0, 100)
        if percent is None:
            return _build_response(
                handler_input, t(loc, "volume_set_missing"), keep_session=True
            )
        return _dispatch_command(
            handler_input,
            "volume_set",
            t(loc, "volume_set", percent=percent),
            percent=percent,
        )


class SimpleActionIntentHandler(AbstractRequestHandler):
    """Handler generico para intents sin parametros adicionales."""

    def __init__(
        self,
        intent_name: str,
        action: str,
        message_key: str,
        force_end_session: bool = False,
    ) -> None:
        self.intent_name = intent_name
        self.action = action
        self.message_key = message_key
        self.force_end_session = force_end_session

    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name(self.intent_name)(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        loc = _locale(handler_input)
        keep = False if self.force_end_session else None
        return _dispatch_command(
            handler_input,
            self.action,
            t(loc, self.message_key),
            keep_session=keep,
        )


class AbrirAppIntentHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name("AbrirAppIntent")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        loc = _locale(handler_input)
        app_id, app_label = _extract_app_slot(handler_input)
        if not app_id or not app_label:
            return _build_response(
                handler_input, t(loc, "open_app_missing"), keep_session=True
            )
        if app_id == "settings" and loc and loc.lower().startswith("en"):
            app_label = "Settings"
        return _dispatch_command(
            handler_input,
            "open_app",
            t(loc, "open_app", app_label=app_label),
            app=app_id,
        )


class BuscarYouTubeIntentHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name("BuscarYouTubeIntent")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        loc = _locale(handler_input)
        raw_query = _get_raw_slot_value(handler_input, "consulta")
        query = raw_query or ""
        if not query:
            return _build_response(
                handler_input, t(loc, "search_youtube_missing"), keep_session=True
            )
        return _dispatch_command(
            handler_input,
            "search_youtube",
            t(loc, "search_youtube", query=query),
            query=query,
        )


class ConsultarEstadoIntentHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name("ConsultarEstadoIntent")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        loc = _locale(handler_input)
        try:
            status = fetch_tv_status()
        except MqttConfigError:
            return _build_response(handler_input, t(loc, "error_config"), keep_session=False)
        except MqttBrokerError:
            return _build_response(handler_input, t(loc, "error_mqtt"))

        if status is None:
            return _build_response(handler_input, t(loc, "status_unknown"))

        if not status.get("online", False):
            return _build_response(handler_input, t(loc, "status_offline"))

        volume_pct = status.get("volumePercent")
        if isinstance(volume_pct, (int, float)):
            muted_suffix = t(loc, "status_muted_suffix") if status.get("muted") else ""
            speech = t(
                loc,
                "status_online",
                volume_pct=int(round(volume_pct)),
                muted_suffix=muted_suffix,
            )
        else:
            speech = t(loc, "status_online_no_vol")
        return _build_response(handler_input, speech)


class HelpIntentHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name("AMAZON.HelpIntent")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        return _build_response(
            handler_input,
            t(_locale(handler_input), "help"),
            keep_session=True,
        )


class CancelOrStopIntentHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name("AMAZON.CancelIntent")(handler_input) or is_intent_name(
            "AMAZON.StopIntent"
        )(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        return _build_response(
            handler_input,
            t(_locale(handler_input), "goodbye"),
            keep_session=False,
        )


class FallbackIntentHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_intent_name("AMAZON.FallbackIntent")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        return _build_response(
            handler_input,
            t(_locale(handler_input), "fallback"),
            keep_session=True,
        )


class SessionEndedRequestHandler(AbstractRequestHandler):
    def can_handle(self, handler_input: HandlerInput) -> bool:
        return is_request_type("SessionEndedRequest")(handler_input)

    def handle(self, handler_input: HandlerInput) -> Response:
        return handler_input.response_builder.response


class CatchAllExceptionHandler(AbstractExceptionHandler):
    def can_handle(self, handler_input: HandlerInput, exception: Exception) -> bool:
        return True

    def handle(self, handler_input: HandlerInput, exception: Exception) -> Response:
        logger.exception("Unhandled Alexa skill error: %s", exception)
        return _build_response(
            handler_input,
            t(_locale(handler_input), "error_generic"),
            keep_session=False,
        )


sb = SkillBuilder()
sb.add_request_handler(LaunchRequestHandler())
sb.add_request_handler(SubirVolumenIntentHandler())
sb.add_request_handler(BajarVolumenIntentHandler())
sb.add_request_handler(FijarVolumenIntentHandler())
sb.add_request_handler(SimpleActionIntentHandler("SilenciarIntent", "mute", "mute"))
sb.add_request_handler(SimpleActionIntentHandler("DesilenciarIntent", "unmute", "unmute"))
sb.add_request_handler(
    SimpleActionIntentHandler(
        "ApagarTeleIntent", "power_off", "power_off", force_end_session=True
    )
)
sb.add_request_handler(
    SimpleActionIntentHandler("MenuApagadoIntent", "power_dialog", "power_dialog")
)
sb.add_request_handler(
    SimpleActionIntentHandler(
        "PausarReanudarIntent", "media_play_pause", "media_play_pause"
    )
)
sb.add_request_handler(
    SimpleActionIntentHandler("ReproducirIntent", "media_play", "media_play")
)
sb.add_request_handler(
    SimpleActionIntentHandler("PausarIntent", "media_pause", "media_pause")
)
sb.add_request_handler(
    SimpleActionIntentHandler("SiguienteIntent", "media_next", "media_next")
)
sb.add_request_handler(
    SimpleActionIntentHandler("AnteriorIntent", "media_previous", "media_previous")
)
sb.add_request_handler(
    SimpleActionIntentHandler("AdelantarIntent", "media_fast_forward", "media_fast_forward")
)
sb.add_request_handler(
    SimpleActionIntentHandler("RetrocederIntent", "media_rewind", "media_rewind")
)
sb.add_request_handler(SimpleActionIntentHandler("IrInicioIntent", "go_home", "go_home"))
sb.add_request_handler(
    SimpleActionIntentHandler("AMAZON.NavigateHomeIntent", "go_home", "go_home")
)
sb.add_request_handler(SimpleActionIntentHandler("VolverAtrasIntent", "go_back", "go_back"))
sb.add_request_handler(
    SimpleActionIntentHandler("AppsRecientesIntent", "open_recents", "open_recents")
)
sb.add_request_handler(AbrirAppIntentHandler())
sb.add_request_handler(BuscarYouTubeIntentHandler())
sb.add_request_handler(ConsultarEstadoIntentHandler())
sb.add_request_handler(HelpIntentHandler())
sb.add_request_handler(CancelOrStopIntentHandler())
sb.add_request_handler(FallbackIntentHandler())
sb.add_request_handler(SessionEndedRequestHandler())
sb.add_exception_handler(CatchAllExceptionHandler())

lambda_handler = sb.lambda_handler()
