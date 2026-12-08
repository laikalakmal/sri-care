import React from "react";
import { createRoot } from "react-dom/client";
import BillingRoute from "./billing/BillingRoute.jsx";
import PortalShell from "./portal/PortalShell.jsx";
import ConnectedPortal from "./portal/ConnectedPortal.jsx";
import { customerRequest, requestJson, signInUrl } from "./portal/portalApi.js";
import "./shell.css";

async function demoRequest(path, options) {
  try {
    return await requestJson(path, options);
  } catch (error) {
    if (error.status !== 401) throw error;
    window.location.assign(signInUrl("/demo/login"));
    throw new Error("Please sign in to continue.");
  }
}

function portalView(path, search) {
  switch (import.meta.env.VITE_SRI_PORTAL) {
    case "phase2":
      return <ConnectedPortal path={path} billing={
        <BillingRoute path={path} search={search} request={customerRequest} />
      } />;
    case "phase1":
      return <PortalShell path={path} />;
    default:
      return <>
        <header className="demo-header"><nav><a href="/bills">Sri-Care</a><a href="/demo/login">Demo account</a></nav></header>
        <main><BillingRoute path={path} search={search} request={demoRequest} /></main>
      </>;
  }
}

createRoot(document.getElementById("root")).render(portalView(location.pathname, location.search));
