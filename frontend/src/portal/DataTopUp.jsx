import React, { useEffect, useState } from "react";
import { customerRequest } from "./portalApi.js";

const path = "/api/services/data-top-ups";
const gb = (dataMb) => `${(dataMb / 1000).toLocaleString("en-LK", { maximumFractionDigits: 3 })} GB`;

export default function DataTopUp() {
  const [summary, setSummary] = useState(null);
  const [attemptId, setAttemptId] = useState(null);
  const [saving, setSaving] = useState(false);
  const [feedback, setFeedback] = useState("");
  const [error, setError] = useState("");
  const pendingId = summary?.pendingOperationId ?? attemptId;

  useEffect(() => {
    const controller = new AbortController();
    customerRequest(path, { signal: controller.signal }).then(setSummary, (failure) => {
      if (!controller.signal.aborted) setError(failure.message);
    });
    return () => controller.abort();
  }, []);

  async function apply() {
    const operationId = pendingId ?? crypto.randomUUID();
    setAttemptId(operationId);
    setSaving(true);
    setError("");
    setFeedback("");
    try {
      const result = await customerRequest(`${path}/${operationId}`, { method: "PUT" });
      setSummary(result.summary);
      if (result.status === "APPLIED") {
        setAttemptId(null);
        setFeedback(`${gb(result.summary.packDataMb)} top-up applied.`);
      }
    } catch (failure) {
      setError(failure.message);
      if (failure.status === 409) {
        setAttemptId(null);
        try {
          setSummary(await customerRequest(path));
        } catch (refreshError) {
          setError(refreshError.message);
        }
      }
    } finally {
      setSaving(false);
    }
  }

  return <article className="portal-service">
    <h2>Data top-up</h2>
    {!summary && !error && <p role="status">Loading data top-ups…</p>}
    {summary && <>
      <p>Total data added <strong>{gb(summary.addedDataMb)}</strong></p>
      {pendingId && <p role="status">Waiting for the provider to confirm the {gb(summary.packDataMb)} top-up.</p>}
      <button type="button" disabled={saving} onClick={apply}>
        {saving ? "Contacting provider…" : pendingId ? "Retry top-up" : `Add ${gb(summary.packDataMb)}`}
      </button>
    </>}
    {feedback && <p role="status">{feedback}</p>}
    {error && <p role="alert">{error}</p>}
  </article>;
}
