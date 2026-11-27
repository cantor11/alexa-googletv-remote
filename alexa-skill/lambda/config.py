"""Configuracion MQTT para la Alexa-Hosted Skill.

En Amazon Developer Console (Alexa-Hosted), las variables de entorno de Lambda
no son editables directamente desde la interfaz web. Por ello, este modulo lee
primero variables de entorno (para despliegue CLI o pruebas) y cae a las
constantes locales de abajo al editar en la consola web.
"""

from dataclasses import dataclass
import os


DEFAULT_MQTT_HOST = "TU_CLUSTER.ala.us-east-1.emqxsl.com"
DEFAULT_MQTT_PORT = 8883
DEFAULT_MQTT_USER = "tv_alexa"
DEFAULT_MQTT_PASS = "TU_PASSWORD"
DEFAULT_TOPIC_PREFIX = "panasonic/tv"


@dataclass(frozen=True)
class MqttSettings:
    host: str
    port: int
    username: str
    password: str
    command_topic: str
    status_topic: str
    connect_timeout_s: float = 1.6
    publish_timeout_s: float = 1.2
    status_timeout_s: float = 1.4

    def is_configured(self) -> bool:
        if not self.host or "TU_CLUSTER" in self.host:
            return False
        if not self.username or not self.password or self.password == "TU_PASSWORD":
            return False
        return 1 <= self.port <= 65535


def load_settings() -> MqttSettings:
    prefix = os.environ.get("MQTT_TOPIC_PREFIX", DEFAULT_TOPIC_PREFIX).strip().strip("/")
    command_topic = os.environ.get("MQTT_COMMAND_TOPIC", f"{prefix}/command").strip()
    status_topic = os.environ.get("MQTT_STATUS_TOPIC", f"{prefix}/status").strip()

    raw_port = os.environ.get("MQTT_PORT", str(DEFAULT_MQTT_PORT)).strip()
    try:
        port = int(raw_port)
    except ValueError:
        port = DEFAULT_MQTT_PORT

    return MqttSettings(
        host=os.environ.get("MQTT_HOST", DEFAULT_MQTT_HOST).strip(),
        port=port,
        username=os.environ.get("MQTT_USER", DEFAULT_MQTT_USER).strip(),
        password=os.environ.get("MQTT_PASS", DEFAULT_MQTT_PASS),
        command_topic=command_topic,
        status_topic=status_topic,
    )
