/* MUSE Browser Agent Content Script — Safe DOM Inspection & Automation */
(() => {
  if (globalThis.__MUSE_CONTENT_LOADED__) return;
  globalThis.__MUSE_CONTENT_LOADED__ = true;

  const SENSITIVE_URL_OR_TEXT_RE = /(captcha|recaptcha|hcaptcha|turnstile|verify you are human|one-time password|enter otp|two-factor|2fa verification)/i;
  const PAYMENT_ACTION_RE = /(place your order|pay now|complete purchase|confirm payment|buy now|send money|wire transfer)/i;

  function showToast(text, accent = '#4f8cff') {
    let el = document.getElementById('muse-agent-toast');
    if (!el) {
      el = document.createElement('div');
      el.id = 'muse-agent-toast';
      Object.assign(el.style, {
        position: 'fixed',
        bottom: '20px',
        right: '20px',
        zIndex: '2147483647',
        background: '#0e1326',
        color: '#e9edff',
        border: `1px solid ${accent}`,
        borderRadius: '12px',
        padding: '10px 14px',
        fontFamily: 'system-ui, sans-serif',
        fontSize: '13px',
        boxShadow: '0 8px 28px rgba(0,0,0,0.45)',
        maxWidth: '320px',
        transition: 'opacity 0.25s ease',
      });
      document.documentElement.appendChild(el);
    }
    el.style.borderColor = accent;
    el.textContent = `MUSE: ${text}`;
    el.style.opacity = '1';
    clearTimeout(globalThis.__museToastTimer);
    globalThis.__museToastTimer = setTimeout(() => {
      if (el) el.style.opacity = '0';
    }, 3200);
  }

  function detectSecurityBarrier() {
    const hasCaptchaFrame = Boolean(
      document.querySelector('iframe[src*="recaptcha"], iframe[src*="hcaptcha"], iframe[src*="challenges.cloudflare"]')
    );
    const hasOtpInput = Boolean(
      document.querySelector('input[autocomplete="one-time-code"], input[name*="otp" i], input[id*="otp" i]')
    );
    const bodySnippet = (document.body?.innerText || '').slice(0, 2500);
    const textHit = SENSITIVE_URL_OR_TEXT_RE.test(bodySnippet);
    if (hasCaptchaFrame) return 'CAPTCHA challenge detected — please complete it manually.';
    if (hasOtpInput) return 'OTP / 2FA verification field detected — please enter your code manually.';
    if (textHit && /captcha|verify you are human|one-time password/i.test(bodySnippet)) {
      return 'Security verification detected — MUSE paused for your safety.';
    }
    return null;
  }

  function isVisible(el) {
    if (!el) return false;
    const rect = el.getBoundingClientRect();
    const style = window.getComputedStyle(el);
    return rect.width > 0 && rect.height > 0 && style.visibility !== 'hidden' && style.display !== 'none';
  }

  function cssPath(el) {
    if (el.id) return `#${CSS.escape(el.id)}`;
    const aria = el.getAttribute('aria-label');
    if (aria && aria.length < 60) return `${el.tagName.toLowerCase()}[aria-label="${CSS.escape(aria)}"]`;
    const name = el.getAttribute('name');
    if (name) return `${el.tagName.toLowerCase()}[name="${CSS.escape(name)}"]`;
    const placeholder = el.getAttribute('placeholder');
    if (placeholder && placeholder.length < 50) {
      return `${el.tagName.toLowerCase()}[placeholder="${CSS.escape(placeholder)}"]`;
    }
    return el.tagName.toLowerCase();
  }

  function snapshotPage() {
    const barrier = detectSecurityBarrier();
    const candidates = Array.from(
      document.querySelectorAll('a[href], button, input, textarea, select, [role="button"], [contenteditable="true"]')
    ).filter(isVisible).slice(0, 60);

    const elements = candidates.map((el, idx) => {
      const museId = `m${idx + 1}`;
      el.setAttribute('data-muse-id', museId);
      const label = (
        el.innerText ||
        el.getAttribute('aria-label') ||
        el.getAttribute('placeholder') ||
        el.getAttribute('title') ||
        el.getAttribute('name') ||
        el.value ||
        ''
      ).trim().slice(0, 90);
      return {
        muse_id: museId,
        tag: el.tagName.toLowerCase(),
        type: el.getAttribute('type') || undefined,
        label,
        selector: cssPath(el),
        href: el.tagName === 'A' ? el.href : undefined,
      };
    });

    const text = (document.body?.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 6000);
    return {
      ok: true,
      url: location.href,
      title: document.title,
      security_barrier: barrier,
      element_count: elements.length,
      elements,
      text_preview: text.slice(0, 2000),
    };
  }

  function resolveElement({ muse_id, selector, label_text }) {
    if (muse_id) {
      const byId = document.querySelector(`[data-muse-id="${CSS.escape(muse_id)}"]`);
      if (byId) return byId;
    }
    if (selector) {
      try {
        const bySel = document.querySelector(selector);
        if (bySel) return bySel;
      } catch {
        // Ignore invalid selector and fall back to text match
      }
    }
    if (label_text) {
      const needle = label_text.toLowerCase();
      const all = Array.from(document.querySelectorAll('a, button, input, [role="button"]'));
      return all.find((el) => {
        const hay = `${el.innerText || ''} ${el.getAttribute('aria-label') || ''} ${el.getAttribute('placeholder') || ''}`.toLowerCase();
        return hay.includes(needle) && isVisible(el);
      }) || null;
    }
    return null;
  }

  function setInputValue(el, value, submit = false) {
    if (el.isContentEditable) {
      el.focus();
      el.textContent = value;
      el.dispatchEvent(new Event('input', { bubbles: true }));
      return;
    }
    const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    const setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
    el.focus();
    if (setter) setter.call(el, value);
    else el.value = value;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
    if (submit) {
      el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', bubbles: true }));
      if (el.form) el.form.requestSubmit ? el.form.requestSubmit() : el.form.submit();
    }
  }

  async function handleAction(action, params = {}) {
    if (action === 'inspect_active_tab' || action === 'read_page_text') {
      const snap = snapshotPage();
      if (action === 'read_page_text') {
        const maxChars = Math.min(Number(params.max_chars || 8000), 20000);
        return {
          ok: true,
          url: snap.url,
          title: snap.title,
          security_barrier: snap.security_barrier,
          text: (document.body?.innerText || '').replace(/\s+/g, ' ').trim().slice(0, maxChars),
        };
      }
      showToast('Inspected active page');
      return snap;
    }

    const barrier = detectSecurityBarrier();
    if (barrier && !params._user_approved) {
      showToast(barrier, '#f59e0b');
      return { ok: false, security_barrier: true, error: barrier };
    }

    if (action === 'click_element') {
      const el = resolveElement(params);
      if (!el) return { ok: false, error: 'Target element not found on page.' };
      const label = (el.innerText || el.getAttribute('aria-label') || '').trim();
      if (PAYMENT_ACTION_RE.test(label) && !params._user_approved) {
        showToast('Paused before purchase/payment button', '#f59e0b');
        return {
          ok: false,
          requires_approval: true,
          error: `Refused to auto-click sensitive button '${label}' without explicit user confirmation.`,
        };
      }
      el.scrollIntoView({ behavior: 'smooth', block: 'center' });
      el.click();
      showToast(`Clicked "${label.slice(0, 40) || el.tagName}"`);
      return { ok: true, clicked: label || el.tagName, url: location.href };
    }

    if (action === 'enter_text') {
      const el = resolveElement(params);
      if (!el) return { ok: false, error: 'Input element not found on page.' };
      if (el.type === 'password') {
        return { ok: false, error: 'MUSE never fills password fields automatically. Please sign in yourself.' };
      }
      setInputValue(el, String(params.text ?? ''), Boolean(params.submit));
      showToast('Entered text');
      return { ok: true, entered_length: String(params.text ?? '').length };
    }

    if (action === 'fill_form') {
      const fields = Array.isArray(params.fields) ? params.fields : [];
      const filled = [];
      for (const f of fields) {
        const el = resolveElement(f);
        if (!el) continue;
        if (el.type === 'password') continue;
        setInputValue(el, String(f.value ?? ''), false);
        filled.push(f.muse_id || f.selector || f.label_text);
      }
      showToast(`Filled ${filled.length} field(s)`);
      return { ok: true, filled_count: filled.length, filled };
    }

    if (action === 'scroll_page') {
      const dir = String(params.direction || 'down').toLowerCase();
      const amount = Number(params.amount || 650);
      if (dir === 'top') window.scrollTo({ top: 0, behavior: 'smooth' });
      else if (dir === 'bottom') window.scrollTo({ top: document.body.scrollHeight, behavior: 'smooth' });
      else window.scrollBy({ top: dir === 'up' ? -amount : amount, behavior: 'smooth' });
      return { ok: true, scroll_y: Math.round(window.scrollY) };
    }

    return { ok: false, error: `Unsupported content action: ${action}` };
  }

  chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
    if (message?.type !== 'MUSE_PAGE_ACTION') return false;
    (async () => {
      try {
        const result = await handleAction(message.action, message.params || {});
        sendResponse(result);
      } catch (err) {
        sendResponse({ ok: false, error: String(err?.message || err) });
      }
    })();
    return true;
  });
})();
