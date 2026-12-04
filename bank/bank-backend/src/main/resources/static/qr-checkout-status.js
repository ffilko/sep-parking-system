const checkout = document.querySelector('[data-status-url]');

if (checkout) {
  const finalStatuses = new Set(['SUCCESS', 'FAILED', 'EXPIRED']);
  const checkStatus = async () => {
    try {
      const response = await fetch(checkout.dataset.statusUrl, {
        cache: 'no-store',
        signal: AbortSignal.timeout(5000),
      });
      if (response.ok && finalStatuses.has(await response.text())) {
        window.location.reload();
        return;
      }
    } catch {
      // Keep the QR visible during a temporary connection failure.
    }
    window.setTimeout(checkStatus, 2500);
  };

  window.setTimeout(checkStatus, 2500);
}
