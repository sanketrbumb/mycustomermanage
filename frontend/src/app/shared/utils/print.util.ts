/**
 * Prints an HTML document inside a hidden same-origin iframe so Chrome does not
 * open a popup tab sharing the same renderer process and block the CRM window.
 */
export function printHtmlDocument(html: string): void {
  const iframe = document.createElement("iframe");
  iframe.style.position = "fixed";
  iframe.style.right = "0";
  iframe.style.bottom = "0";
  iframe.style.width = "0";
  iframe.style.height = "0";
  iframe.style.border = "0";
  iframe.style.visibility = "hidden";
  iframe.setAttribute("aria-hidden", "true");
  document.body.appendChild(iframe);

  const cleanup = () => {
    try {
      iframe.remove();
    } catch { }
  };

  const doc = iframe.contentDocument ?? iframe.contentWindow?.document;
  if (!doc || !iframe.contentWindow) {
    cleanup();
    return;
  }

  let printed = false;
  const triggerPrint = () => {
    if (printed) return;
    printed = true;
    try {
      iframe.contentWindow?.addEventListener("afterprint", () => setTimeout(cleanup, 100), { once: true });
      iframe.contentWindow?.print();
    } catch {
      cleanup();
    }
    setTimeout(cleanup, 60000);
  };

  iframe.onload = triggerPrint;
  doc.open();
  doc.write(html);
  doc.close();
  setTimeout(triggerPrint, 100);
}
