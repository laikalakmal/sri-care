import React, { useEffect, useRef, useState } from "react";
import { customerRequest } from "./portalApi.js";

const timeFormat = new Intl.DateTimeFormat("en-LK", { dateStyle: "short", timeStyle: "short" });

function mergeMessages(existing, incoming) {
  if (!incoming?.length) return existing;
  const seen = new Set(existing.map((item) => item.seq));
  const additions = incoming.filter((item) => !seen.has(item.seq));
  return additions.length ? [...existing, ...additions] : existing;
}

export default function Chat() {
  const [messages, setMessages] = useState([]);
  const [loading, setLoading] = useState(true);
  const [sending, setSending] = useState(false);
  const [draft, setDraft] = useState("");
  const [error, setError] = useState("");
  const lastSeqRef = useRef(0);
  const bottomRef = useRef(null);

  useEffect(() => {
    let active = true;
    let timer;

    async function poll() {
      try {
        const incoming = await customerRequest(`/api/chat/messages?afterSeq=${lastSeqRef.current}`);
        if (!active) return;
        if (incoming.length > 0) {
          lastSeqRef.current = incoming[incoming.length - 1].seq;
          setMessages((current) => mergeMessages(current, incoming));
        }
        setError("");
      } catch (failure) {
        if (active) {
          setError(failure.status >= 500 || failure.status === undefined
            ? "Customer care chat is temporarily unavailable."
            : failure.message);
        }
      } finally {
        if (active) {
          setLoading(false);
          timer = setTimeout(poll, 2500);
        }
      }
    }

    poll();
    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, []);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages.length]);

  async function sendMessage(event) {
    event.preventDefault();
    const body = draft.trim();
    if (!body) return;
    setSending(true);
    setError("");
    try {
      const created = await customerRequest("/api/chat/messages", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ body }),
      });
      if (created.length > 0) {
        lastSeqRef.current = Math.max(lastSeqRef.current, created[created.length - 1].seq);
        setMessages((current) => mergeMessages(current, created));
      }
      setDraft("");
    } catch (failure) {
      setError(failure.message);
    } finally {
      setSending(false);
    }
  }

  return <section className="portal-chat" aria-labelledby="chat-heading">
    <h1 id="chat-heading">Customer care chat</h1>
    <p>Message a Sri Tel customer care agent about billing, roaming, ring-in tones, or data top-ups.</p>
    {loading && <p role="status">Loading conversation…</p>}
    {error && <p role="alert">{error}</p>}
    <div className="chat-log" role="log" aria-live="polite" aria-label="Chat messages">
      {!loading && messages.length === 0 && (
        <p className="chat-empty">Start a conversation below. Your chat history is saved to your account.</p>
      )}
      {messages.map((item) => (
        <article key={item.seq} className={`chat-bubble chat-${item.sender.toLowerCase()}`}>
          <header className="chat-meta">
            <strong>{item.sender === "CUSTOMER" ? "You" : "Sri Tel Agent"}</strong>
            {item.sentAt && <time dateTime={item.sentAt}>{timeFormat.format(new Date(item.sentAt))}</time>}
          </header>
          <p>{item.body}</p>
        </article>
      ))}
      <div ref={bottomRef} />
    </div>
    <form className="chat-form" onSubmit={sendMessage}>
      <label htmlFor="chat-input" className="sr-only">Message</label>
      <input
        id="chat-input"
        name="body"
        type="text"
        value={draft}
        onChange={(event) => setDraft(event.target.value)}
        placeholder="Type your message…"
        maxLength={1000}
        disabled={sending}
        required
      />
      <button type="submit" disabled={sending || !draft.trim()}>
        {sending ? "Sending…" : "Send"}
      </button>
    </form>
  </section>;
}
