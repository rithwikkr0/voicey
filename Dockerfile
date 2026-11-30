FROM python:3.11-slim-bookworm
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /app
COPY web/requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
RUN python -c "from hashlib import sha256; from pathlib import Path; from urllib.request import urlretrieve; from zipfile import ZipFile; p=Path('/tmp/model.zip'); urlretrieve('https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip',p); assert sha256(p.read_bytes()).hexdigest()=='30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498'; ZipFile(p).extractall('/opt/voicey'); p.unlink()"
COPY licenses/Apache-2.0.txt /opt/voicey/LICENSE-APACHE-2.0.txt
COPY web/ /app/
USER 65534:65534
EXPOSE 3000
CMD ["python", "server.py"]
