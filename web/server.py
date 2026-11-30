"""Voicey's local browser demo and Vosk speech endpoint."""

import argparse
import io
import json
import logging
import os
from pathlib import Path
from threading import BoundedSemaphore
import wave
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import vosk

RATE = 16_000
LIMIT = 30 * RATE
DEFAULT_MODEL = "/opt/voicey/vosk-model-small-en-us-0.15"
PUBLIC = Path(__file__).resolve().with_name("public")
ASSETS = {
    "/": ("index.html", "text/html"),
    "/style.css": ("style.css", "text/css"),
    "/app.js": ("app.js", "text/javascript"),
}
SLOTS = BoundedSemaphore(2)
LOG = logging.getLogger("voicey")


def transcribe(data, model):
    try:
        with wave.open(io.BytesIO(data)) as audio:
            if (
                (audio.getnchannels(), audio.getsampwidth(), audio.getframerate()) != (1, 2, RATE)
                or not 0 < audio.getnframes() <= LIMIT
            ):
                raise ValueError("Use short, mono, 16 kHz PCM audio.")
            pcm = audio.readframes(audio.getnframes())
            if len(pcm) != audio.getnframes() * 2:
                raise ValueError("The audio file is incomplete.")
    except (EOFError, wave.Error) as error:
        raise ValueError("Could not read that audio.") from error

    recognizer = vosk.KaldiRecognizer(model, RATE)
    parts = []
    for start in range(0, len(pcm), 8_000):
        if recognizer.AcceptWaveform(pcm[start:start + 8_000]):
            parts.append(json.loads(recognizer.Result()).get("text", ""))
    parts.append(json.loads(recognizer.FinalResult()).get("text", ""))
    return " ".join(part for part in parts if part)


class VoiceyServer(ThreadingHTTPServer):
    def __init__(self, address, model):
        self.model = model
        super().__init__(address, Handler)

    def get_request(self):
        connection, address = super().get_request()
        connection.settimeout(12)
        return connection, address


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def respond(self, status, body, mime="application/json"):
        self.send_response(status)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Permissions-Policy", "microphone=(self), camera=()")
        self.send_header("Content-Security-Policy", "default-src 'self'; object-src 'none'; frame-ancestors 'none'")
        self.end_headers()
        if self.command != "HEAD":
            try:
                self.wfile.write(body)
            except (BrokenPipeError, ConnectionResetError, TimeoutError):
                pass

    def reply(self, status, **fields):
        self.respond(status, json.dumps(fields).encode("utf-8"))

    def do_GET(self):
        if self.path == "/api/health":
            self.reply(200, ready=self.server.model is not None, backend="Vosk · English")
        elif self.path in ASSETS:
            filename, mime = ASSETS[self.path]
            self.respond(200, (PUBLIC / filename).read_bytes(), f"{mime}; charset=utf-8")
        else:
            self.reply(404, error="Page not found.")

    do_HEAD = do_GET

    def do_POST(self):
        if self.path != "/api/transcribe":
            self.reply(404, error="Page not found.")
            return
        if self.server.model is None:
            self.reply(503, error="The speech model is unavailable. You can type instead.")
            return
        origin = self.headers.get("Origin")
        if origin and not any(origin == f"{scheme}://{self.headers.get('Host', '')}" for scheme in ("http", "https")):
            self.reply(403, error="Use Voicey directly in its own tab.")
            return
        if self.headers.get_content_type() != "audio/wav":
            self.reply(415, error="Send an audio/wav clip.")
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            length = 0
        if not 0 < length <= LIMIT * 2 + 4096:
            self.reply(413, error="Choose audio under 30 seconds.")
            return
        if not SLOTS.acquire(blocking=False):
            self.reply(503, error="Speech is busy. Try again in a moment.")
            return
        try:
            data = self.rfile.read(length)
            if len(data) != length:
                raise ValueError("The audio file is incomplete.")
            text = transcribe(data, self.server.model)
        except ValueError as error:
            self.reply(400, error=str(error))
            return
        except TimeoutError:
            self.reply(408, error="Audio transfer timed out. Please try again.")
            return
        except Exception:
            LOG.exception("Vosk could not process the clip")
            self.reply(500, error="Recognition failed. Try again or type instead.")
            return
        finally:
            SLOTS.release()
        if text:
            self.reply(200, text=text)
        else:
            self.reply(422, error="No clear speech was found. Try again or type instead.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=3000)
    parser.add_argument("--model", default=os.environ.get("VOICEY_MODEL", DEFAULT_MODEL))
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO)
    vosk.SetLogLevel(-1)
    try:
        model = vosk.Model(args.model)
    except Exception:
        LOG.warning("Speech model unavailable. The typed workflow is still enabled.")
        model = None
    with VoiceyServer(("0.0.0.0", args.port), model) as server:
        LOG.info("Voicey is listening on port %s", args.port)
        server.serve_forever()
