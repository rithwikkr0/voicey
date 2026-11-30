const byId = (id) => document.getElementById(id);
const mic = byId("microphone");
const stop = byId("stop");
const cancel = byId("cancel");
const recording = byId("audio-file");
const draft = byId("draft");
const find = byId("find");
const send = byId("send");
const form = byId("reminder-form");
const taskField = byId("task");
const dateField = byId("date");
const timeField = byId("time");
const RATE = 16000;
const MAX_TIME = 25;
const recorderSupported = Boolean(navigator.mediaDevices?.getUserMedia && window.MediaRecorder && window.AudioContext);
let backendReady = false;
let sequence = 0;
let phase = "idle";
let active = null;
let fetchAbort = null;
let reminders = [];

try {
  const saved = JSON.parse(localStorage.getItem("voicey-confirmed-reminders") ?? "[]");
  if (Array.isArray(saved)) {
    reminders = saved.filter((item) => typeof item.task === "string" && Number.isFinite(item.when)).slice(-30);
  }
} catch {
  // The demo remains usable when browser storage is disabled.
}

function message(id, text, error = false) {
  const element = byId(id);
  element.textContent = text;
  element.toggleAttribute("data-error", error);
}

function setPhase(next) {
  phase = next;
  mic.hidden = next !== "idle";
  mic.disabled = !backendReady;
  stop.hidden = next !== "recording";
  cancel.hidden = next === "idle";
  recording.disabled = !backendReady || next !== "idle";
  recording.parentElement.toggleAttribute("data-busy", recording.disabled);
}

async function checkBackend() {
  try {
    const reply = await fetch("/api/health");
    const status = await reply.json();
    if (!reply.ok) throw new Error("Speech service is unavailable.");
    backendReady = status.ready;
    byId("backend").textContent = backendReady ? status.backend + " · local server" : "Speech model unavailable";
    if (!backendReady) {
      message("microphone-state", "Speech model unavailable. The typed demo is ready.", true);
    } else if (!recorderSupported) {
      message("microphone-state", "Microphone capture is unavailable here. Open localhost or HTTPS in a compatible browser, choose a recording, or try Android.", true);
    }
  } catch {
    byId("backend").textContent = "Speech service unavailable";
    message("microphone-state", "Speech service unavailable. You can still type a draft.", true);
  } finally {
    setPhase(phase);
  }
}

function release(capture) {
  clearTimeout(capture.timer);
  capture.stream.getTracks().forEach((track) => track.stop());
  if (active === capture) active = null;
}

function cancelCapture() {
  sequence++;
  fetchAbort?.abort();
  if (active) {
    if (active.recorder.state !== "inactive") active.recorder.stop();
    release(active);
  }
  setPhase("idle");
  message("microphone-state", "Canceled. Microphone off.");
}

function stopCapture() {
  if (!active || phase !== "recording") return;
  const capture = active;
  setPhase("processing");
  message("microphone-state", "Microphone off. Transcribing with Vosk…");
  capture.recorder.stop();
  release(capture);
}

async function startCapture() {
  if (phase !== "idle" || !backendReady) return;
  if (!recorderSupported) {
    message("microphone-state", "Microphone unavailable. Use localhost or HTTPS, choose a recording, or try the Android demo.", true);
    return;
  }
  const id = ++sequence;
  setPhase("requesting");
  message("microphone-state", "Waiting for microphone permission…");
  let stream;
  try {
    stream = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1 } });
    if (id !== sequence) {
      stream.getTracks().forEach((track) => track.stop());
      return;
    }
    const recorder = new MediaRecorder(stream);
    const capture = { recorder, stream, timer: 0 };
    active = capture;
    const chunks = [];
    recorder.ondataavailable = ({ data }) => {
      if (data.size) chunks.push(data);
    };
    recorder.onstop = () => {
      release(capture);
      if (id === sequence) recognize(new Blob(chunks, { type: recorder.mimeType }), id, "microphone");
    };
    recorder.onerror = () => {
      release(capture);
      if (id !== sequence) return;
      sequence++;
      setPhase("idle");
      message("microphone-state", "The browser stopped recording. Try again or type.", true);
    };
    recorder.start();
    capture.timer = setTimeout(stopCapture, MAX_TIME * 1000);
    setPhase("recording");
    message("microphone-state", "Microphone allowed. Recording · up to 25 seconds.");
  } catch (error) {
    stream?.getTracks().forEach((track) => track.stop());
    if (id !== sequence) return;
    if (active && active.stream === stream) release(active);
    setPhase("idle");
    const detail = error.name === "NotAllowedError"
      ? "Microphone permission was denied or blocked. You can allow it in your browser, choose a recording, or type."
      : "Could not start the microphone. Check the input device or choose a recording.";
    message("microphone-state", detail, true);
  }
}

async function makeWav(blob) {
  if (!blob.size || blob.size > 8 * 1024 * 1024) {
    throw new Error("Choose a short audio recording under 8 MB.");
  }
  const audio = new AudioContext();
  let clip;
  try {
    clip = await audio.decodeAudioData(await blob.arrayBuffer());
  } catch {
    throw new Error("The browser could not decode that recording. Try WAV audio or use the microphone.");
  } finally {
    await audio.close();
  }
  if (clip.duration > 30) throw new Error("Choose a recording of 30 seconds or less.");
  const offline = new OfflineAudioContext(1, Math.max(1, Math.round(clip.duration * RATE)), RATE);
  const source = offline.createBufferSource();
  source.buffer = clip;
  source.connect(offline.destination);
  source.start();
  const result = await offline.startRendering();
  const pcm = result.getChannelData(0);
  const buffer = new ArrayBuffer(44 + 2 * pcm.length);
  const view = new DataView(buffer);
  const ascii = (offset, text) => [...text].forEach((char, i) => view.setUint8(offset + i, char.charCodeAt(0)));
  ascii(0, "RIFF");
  view.setUint32(4, buffer.byteLength - 8, true);
  ascii(8, "WAVE");
  ascii(12, "fmt ");
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, 1, true);
  view.setUint32(24, RATE, true);
  view.setUint32(28, RATE * 2, true);
  view.setUint16(32, 2, true);
  view.setUint16(34, 16, true);
  ascii(36, "data");
  view.setUint32(40, buffer.byteLength - 44, true);
  pcm.forEach((value, i) => {
    const limited = Math.max(-1, Math.min(1, value));
    view.setInt16(44 + i * 2, limited * (limited < 0 ? 32768 : 32767), true);
  });
  return buffer;
}

async function recognize(blob, id, input) {
  if (id !== sequence) return;
  setPhase("processing");
  message("microphone-state", input === "file" ? "Recording selected. Transcribing with Vosk…" : "Microphone off. Transcribing with Vosk…");
  const abort = new AbortController();
  fetchAbort = abort;
  try {
    const wav = await makeWav(blob);
    if (id !== sequence) return;
    const response = await fetch("/api/transcribe", {
      method: "POST", headers: { "Content-Type": "audio/wav" },
      body: wav, signal: abort.signal,
    });
    const result = await response.json();
    if (id !== sequence) return;
    if (!response.ok || !result.text) throw new Error(result.error || "Recognition returned no text.");
    const separator = draft.value.trimEnd() ? " " : "";
    draft.value = (draft.value.trimEnd() + separator + result.text).slice(0, draft.maxLength);
    refreshDraft();
    message("microphone-state", "Transcribed from " + input + " with Vosk. Review and edit the words below.");
  } catch (error) {
    if (id === sequence) message("microphone-state", error.message || "Could not transcribe that audio. Try again or type instead.", true);
  } finally {
    if (fetchAbort === abort) fetchAbort = null;
    if (id === sequence) setPhase("idle");
  }
}

function refreshDraft() {
  find.disabled = send.disabled = !draft.value.trim();
}

function dateString(date) {
  const part = (n) => String(n).padStart(2, "0");
  return [date.getFullYear(), part(date.getMonth() + 1), part(date.getDate())].join("-");
}

function commitment(text) {
  const match = /\b(?:i\s+(?:will|am going to)|i['’]ll)\s+([^.!?\n]+)/i.exec(text);
  if (!match || /\b(?:said|told|says|asked)\b/i.test(text.slice(0, match.index).split(/[.!?]/).at(-1))) return null;
  const clause = match[1].trim();
  if (/^(?:not|never)\b/i.test(clause)) return null;
  const date = new Date();
  if (/\btomorrow\b/i.test(clause)) date.setDate(date.getDate() + 1);
  const hasDate = /\b(?:today|tomorrow)\b/i.test(clause);
  const task = clause.replace(/\b(?:today|tomorrow)\b.*$/i, "").trim().replace(/[,;:]$/, "");
  return task ? { task: task[0].toUpperCase() + task.slice(1), date: hasDate ? dateString(date) : "" } : null;
}

function renderReminders() {
  const list = byId("reminder-log");
  list.replaceChildren();
  byId("reminder-empty").hidden = Boolean(reminders.length);
  reminders.forEach(({ task, when }) => {
    const item = document.createElement("li");
    const time = document.createElement("time");
    time.dateTime = new Date(when).toISOString();
    time.textContent = new Date(when).toLocaleString();
    if (when <= Date.now()) time.textContent = "Due · " + time.textContent;
    item.append(document.createTextNode(task), time);
    list.append(item);
  });
}

mic.addEventListener("click", startCapture);
stop.addEventListener("click", stopCapture);
cancel.addEventListener("click", cancelCapture);
recording.addEventListener("change", () => {
  const file = recording.files[0];
  recording.value = "";
  if (file && phase === "idle" && backendReady) recognize(file, ++sequence, "file");
});
draft.addEventListener("input", refreshDraft);
find.addEventListener("click", () => {
  const suggestion = commitment(draft.value);
  if (!suggestion) {
    form.hidden = true;
    message("feedback", "No clear first-person commitment found.");
    return;
  }
  message("feedback", "");
  message("reminder-status", "");
  taskField.value = suggestion.task.slice(0, taskField.maxLength);
  dateField.min = dateString(new Date());
  dateField.value = suggestion.date;
  timeField.value = "";
  form.hidden = false;
  taskField.focus();
});
byId("dismiss").addEventListener("click", () => {
  form.hidden = true;
  message("feedback", "Reminder dismissed.");
  find.focus();
});
form.addEventListener("submit", (event) => {
  event.preventDefault();
  const task = taskField.value.trim();
  const when = new Date(dateField.value + "T" + timeField.value).getTime();
  if (!task || !Number.isFinite(when) || when <= Date.now()) {
    message("reminder-status", "Enter a task and a future date and time.", true);
    return;
  }
  reminders = [...reminders, { task, when }].slice(-30);
  let saved = true;
  try {
    localStorage.setItem("voicey-confirmed-reminders", JSON.stringify(reminders));
  } catch {
    saved = false;
  }
  renderReminders();
  form.hidden = true;
  message("feedback", saved ? "Reminder confirmed. It will appear as due while this page is open." : "Reminder confirmed for this tab. Browser storage is unavailable.");
});
send.addEventListener("click", () => {
  const text = draft.value.trim();
  if (!text) return;
  const item = document.createElement("li");
  item.textContent = text;
  byId("chat-log").append(item);
  byId("chat-empty").hidden = true;
  draft.value = "";
  form.hidden = true;
  refreshDraft();
  message("feedback", "Message added to the local demo chat.");
});
window.addEventListener("pagehide", () => {
  if (phase !== "idle") cancelCapture();
});
setInterval(() => {
  if (reminders.length) renderReminders();
}, 15_000);
setPhase("idle");
renderReminders();
checkBackend();
