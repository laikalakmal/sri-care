import React from "react";
import { createRoot } from "react-dom/client";
import { BillHistory, BillDetails, PaymentReturn } from "./billing/BillingPages.jsx";
import PortalShell from "./portal/PortalShell.jsx";
import "./shell.css";

async function request(path, options) {
  const response = await fetch(path, options);
  if (response.status === 401) {
    window.location.assign("/demo/login?next=" + encodeURIComponent(window.location.pathname + window.location.search));
    throw new Error("Please sign in to continue.");
  }
  if (!response.ok) {
    const error = await response.json().catch(() => ({}));
    throw new Error(error.message ?? `Request failed (${response.status}).`);
  }
  return response.json();
}

const path = window.location.pathname;
const id = path.match(/^\/bills\/([\da-f-]{36})$/i)?.[1];
const view = path === "/bills/return" ? <PaymentReturn request={request} paymentId={new URLSearchParams(location.search).get("paymentId")}/>
  : id ? <BillDetails request={request} billId={id}/> : <BillHistory request={request}/>;

createRoot(document.getElementById("root")).render(
  import.meta.env.VITE_SRI_PORTAL === "phase1" ? <PortalShell path={path}/> : <>
    <header className="demo-header"><nav><a href="/bills">Sri-Care</a><a href="/demo/login">Demo account</a></nav></header>
    <main>{view}</main>
  </>,
);
