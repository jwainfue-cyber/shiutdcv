package com.example.browser

object XAutoSignupHelper {

    fun isXUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val low = url.lowercase()
        return low.contains("x.com") || low.contains("twitter.com")
    }

    fun buildToggleFlagScript(enabled: Boolean): String {
        return """
            (function() {
              try {
                window.__blastXAutoEnabled = Boolean($enabled);
                if ($enabled && typeof window.__blastXRunAutoStep === 'function') {
                  window.__blastXRunAutoStep();
                }
              } catch (_) {}
            })();
        """.trimIndent()
    }

    fun buildInstallScript(enabled: Boolean): String {
        return """
            (function() {
              try {
                window.__blastXAutoEnabled = Boolean($enabled);
                if (window.__blastXAutoInstalled) {
                  if ($enabled && typeof window.__blastXRunAutoStep === 'function') {
                    window.__blastXRunAutoStep();
                  }
                  return;
                }
                window.__blastXAutoInstalled = true;

                const BD_NAMES = [
                  "Tahmid Hasan", "Nusrat Jahan", "Tanvir Ahmed", "Farhana Akter",
                  "Rafiqul Islam", "Sadia Afrin", "Mehedi Hasan", "Tasnim Tabassum",
                  "Shakib Mahmud", "Mim Akter", "Rashedul Karim", "Sumaiya Rahman",
                  "Naimur Rahman", "Jannatul Ferdous", "Ariful Islam", "Mahmudul Hasan",
                  "Nadia Sultana", "Sabbir Hossain", "Lamia Islam", "Asifur Rahman",
                  "Fariha Tasnim", "Tariqul Islam", "Tanjila Khatun", "Kamrul Hasan",
                  "Sharmin Sultana", "Hasibul Islam", "Maliha Chowdhury", "Mushfiqur Rahman",
                  "Afia Anjum", "Shakil Ahmed", "Raisa Tabassum", "Imran Hossain",
                  "Nishat Tasnim", "Ashraful Alam", "Samira Khan", "Fahim Chowdhury",
                  "Tania Akter", "Rakibul Hasan", "Mehzabin Chowdhury", "Sohel Rana",
                  "Sabina Yasmin", "Jubayer Ahmed", "Nafisa Rahman", "Habibur Rahman",
                  "Ayesha Siddika", "Touhidul Islam", "Rima Akter", "Zahid Hasan",
                  "Monira Begum", "Saiful Islam", "Tahmina Akter", "Mahfuzur Rahman"
                ];

                const MONTHS = [
                  "January", "February", "March", "April", "May", "June",
                  "July", "August", "September", "October", "November", "December"
                ];

                let activeCycleId = -1;
                let pickedFullName = '';
                let pickedDob = null;
                let emailFilledAt = 0;
                let emailContinueClickedAt = 0;
                let emailContinueSawLoading = false;
                let emailContinueSettledAt = 0;
                let emailContinueBtnRef = null;
                let emailContinueRetries = 0;
                let emailSomethingWrongCount = 0;
                let emailSomethingWrongAt = 0;
                let signupOtpReqAt = 0;
                let signupOtpFilledAt = 0;
                let dobSubmittedAt = 0;
                let accountFilledAt = 0;
                let privacyClickedAt = 0;
                let loginVerificationNavAt = 0;
                let authAppClickedAt = 0;
                let pwdConfirmClickedAt = 0;
                let sendCodeClickedAt = 0;
                let getStartedClickedAt = 0;
                let backToLinkClickedAt = 0;
                let twoFaOtpReqAt = 0;
                let twoFaOtpFilledAt = 0;
                let twoFaConfirmClickedAt = 0;
                let twoFaLastErrorText = '';
                let qrCaptureAttemptAt = 0;
                let qrNextClickedAt = 0;
                let cantScanClickedAt = 0;
                let totpSubmittedAt = 0;
                let doneClickedAt = 0;
                let postPrivacyDetectedAt = 0;
                let lastCompletedAttemptAt = 0;
                let accountCreatedReported = false;
                let completedReported = false;
                let humanReported = false;
                let lastCreateAccClickAt = 0;
                let svgQrCache = {};
                let lastReportedXPageKey = '';

                function resetCycleState(newCid) {
                  activeCycleId = newCid;
                  pickedFullName = BD_NAMES[Math.floor(Math.random() * BD_NAMES.length)];
                  const now = new Date();
                  const age = 21 + Math.floor(Math.random() * 17); // strictly > 20 years (21..37)
                  const year = now.getFullYear() - age;
                  const month = 1 + Math.floor(Math.random() * 12);
                  const day = 1 + Math.floor(Math.random() * 28);
                  pickedDob = { year, month, day };
                  emailFilledAt = 0;
                  emailContinueClickedAt = 0;
                  emailContinueSawLoading = false;
                  emailContinueSettledAt = 0;
                  emailContinueBtnRef = null;
                  emailContinueRetries = 0;
                  emailSomethingWrongCount = 0;
                  emailSomethingWrongAt = 0;
                  signupOtpReqAt = 0;
                  signupOtpFilledAt = 0;
                  dobSubmittedAt = 0;
                  accountFilledAt = 0;
                  privacyClickedAt = 0;
                  loginVerificationNavAt = 0;
                  authAppClickedAt = 0;
                  pwdConfirmClickedAt = 0;
                  sendCodeClickedAt = 0;
                  getStartedClickedAt = 0;
                  backToLinkClickedAt = 0;
                  twoFaOtpReqAt = 0;
                  twoFaOtpFilledAt = 0;
                  twoFaConfirmClickedAt = 0;
                  twoFaLastErrorText = '';
                  qrCaptureAttemptAt = 0;
                  qrNextClickedAt = 0;
                  cantScanClickedAt = 0;
                  totpSubmittedAt = 0;
                  doneClickedAt = 0;
                  postPrivacyDetectedAt = 0;
                  lastCompletedAttemptAt = 0;
                  accountCreatedReported = false;
                  completedReported = false;
                  humanReported = false;
                  lastCreateAccClickAt = 0;
                  svgQrCache = {};
                  lastReportedXPageKey = '';
                  window.__blastXBrowserDone = false;
                  try { sessionStorage.removeItem('__blastXBrowserDoneCycle'); } catch (_) {}
                  try { sessionStorage.removeItem('__blastXBrowserDone'); } catch (_) {}
                }

                function reportXAccountCreatedOnce(cid) {
                  if (accountCreatedReported || !cid || cid <= 0) return;
                  try {
                    if (sessionStorage.getItem('__blastXAccCreated_' + cid) === '1') {
                      accountCreatedReported = true;
                      return;
                    }
                  } catch (_) {}
                  accountCreatedReported = true;
                  try { sessionStorage.setItem('__blastXAccCreated_' + cid, '1'); } catch (_) {}
                  try {
                    if (window.BlastAutoBridge && typeof window.BlastAutoBridge.onXAccountCreated === 'function') {
                      window.BlastAutoBridge.onXAccountCreated(cid);
                    }
                  } catch (_) {}
                }

                function markPrivacyClicked(cid) {
                  privacyClickedAt = Date.now();
                  try {
                    if (cid > 0) sessionStorage.setItem('__blastXPriv_' + cid, String(privacyClickedAt));
                  } catch (_) {}
                  try {
                    if (window.BlastAutoBridge && typeof window.BlastAutoBridge.markXPrivacyClicked === 'function') {
                      window.BlastAutoBridge.markXPrivacyClicked(cid);
                    }
                  } catch (_) {}
                }

                function getPrivacyClickedAt(cid) {
                  if (privacyClickedAt > 0) return privacyClickedAt;
                  try {
                    if (cid > 0) {
                      const v = parseInt(sessionStorage.getItem('__blastXPriv_' + cid) || '0', 10);
                      if (v > 0) {
                        privacyClickedAt = v;
                        return v;
                      }
                    }
                  } catch (_) {}
                  try {
                    if (cid > 0 && window.BlastAutoBridge && typeof window.BlastAutoBridge.isXPrivacyClicked === 'function') {
                      if (window.BlastAutoBridge.isXPrivacyClicked(cid)) {
                        privacyClickedAt = Date.now() - 1500;
                        return privacyClickedAt;
                      }
                    }
                  } catch (_) {}
                  return 0;
                }

                function readState() {
                  try {
                    if (window.BlastAutoBridge && typeof window.BlastAutoBridge.getXStateJson === 'function') {
                      const raw = window.BlastAutoBridge.getXStateJson();
                      if (raw) return JSON.parse(raw);
                    }
                  } catch (_) {}
                  return { xAutoEnabled: false };
                }

                function isVisible(el) {
                  if (!el || !el.isConnected) return false;
                  try {
                    let cur = el;
                    while (cur && cur !== document.body && cur !== document.documentElement) {
                      if (cur.hasAttribute('hidden') || cur.hasAttribute('inert')) return false;
                      if (cur.getAttribute('aria-hidden') === 'true') return false;
                      const st = window.getComputedStyle(cur);
                      if (st.display === 'none' || st.visibility === 'hidden' || parseFloat(st.opacity) === 0) return false;
                      cur = cur.parentElement;
                    }
                    const r = el.getBoundingClientRect();
                    return r.width >= 4 && r.height >= 4 && r.right > 0 && r.left < (window.innerWidth || 500);
                  } catch (_) {
                    return false;
                  }
                }

                function isDisabled(el) {
                  if (!el) return true;
                  try {
                    if (el.disabled === true || el.hasAttribute('disabled')) return true;
                    if (el.getAttribute('aria-disabled') === 'true') return true;
                    if (el.closest('[aria-disabled="true"]')) return true;
                    const st = window.getComputedStyle(el);
                    if (st.pointerEvents === 'none') return true;
                    if (parseFloat(st.opacity) < 0.65) return true;
                    const bg = st.backgroundColor || '';
                    if (bg.includes('0.5)') && el.getAttribute('role') === 'button') return true;
                  } catch (_) {}
                  return false;
                }

                function hasAnimatedSpinner(root) {
                  if (!root || !isVisible(root)) return false;
                  try {
                    if (root.matches && root.matches('[role="progressbar"], [aria-busy="true"]')) return true;
                    if (root.querySelector && root.querySelector('[role="progressbar"], [aria-busy="true"]')) return true;
                    const allNodes = [root, ...(root.querySelectorAll ? root.querySelectorAll('*') : [])];
                    for (const node of allNodes) {
                      if (!isVisible(node)) continue;
                      const tag = (node.tagName || '').toLowerCase();
                      if (tag === 'animate' || tag === 'animatetransform' || tag === 'animatemotion') return true;
                      const cs = window.getComputedStyle(node);
                      const animName = (cs.animationName || '').toLowerCase();
                      const animDur = parseFloat(cs.animationDuration || '0') || 0;
                      if (animName && animName !== 'none' && animDur > 0) return true;
                    }
                    const svgs = root.tagName && root.tagName.toLowerCase() === 'svg'
                      ? [root]
                      : [...(root.querySelectorAll ? root.querySelectorAll('svg') : [])];
                    for (const svg of svgs) {
                      if (!isVisible(svg)) continue;
                      const r = svg.getBoundingClientRect();
                      const btn = svg.closest && svg.closest('button, [role="button"]');
                      if (btn && r.width >= 10 && r.width <= 42 && r.height >= 10 && r.height <= 42) {
                        const btnTxt = getBtnText(btn);
                        if (!btnTxt || btnTxt.length <= 2) return true;
                      }
                    }
                  } catch (_) {}
                  return false;
                }

                function isEmailContinueStillLoading(elapsedAfterCont) {
                  try {
                    if (document.readyState && document.readyState !== 'complete') return true;
                    if ([...document.querySelectorAll('[role="progressbar"], [aria-busy="true"]')].some(isVisible)) {
                      return true;
                    }
                    if (emailContinueBtnRef && emailContinueBtnRef.isConnected && isVisible(emailContinueBtnRef)) {
                      if (hasAnimatedSpinner(emailContinueBtnRef)) return true;
                      if (elapsedAfterCont < 15000 && isDisabled(emailContinueBtnRef)) return true;
                    }
                    const btns = [...document.querySelectorAll('button, div[role="button"], span[role="button"], input[type="submit"]')];
                    for (const btn of btns) {
                      if (!isVisible(btn)) continue;
                      const txt = getBtnText(btn);
                      if (/^continue$|^next$/i.test(txt)) {
                        if (hasAnimatedSpinner(btn)) return true;
                        if (elapsedAfterCont < 15000 && isDisabled(btn)) return true;
                      } else if (!txt && hasAnimatedSpinner(btn)) {
                        const r = btn.getBoundingClientRect();
                        if (r.width >= 80 && r.height >= 28) return true;
                      }
                    }
                  } catch (_) {}
                  return false;
                }

                function checkEmailContinueWaitOrRetry(now, cid, lowText) {
                  const elapsedAfterCont = now - emailContinueClickedAt;
                  const continueBusy = isEmailContinueStillLoading(elapsedAfterCont);

                  if (continueBusy) {
                    emailContinueSawLoading = true;
                    emailContinueSettledAt = 0;
                    if (elapsedAfterCont < 25000) {
                      return;
                    }
                  }

                  if (!continueBusy && !emailContinueSawLoading && elapsedAfterCont < 700) {
                    return;
                  }

                  if (emailContinueSettledAt === 0) {
                    emailContinueSettledAt = now;
                  }

                  const settledElapsed = now - emailContinueSettledAt;
                  if (settledElapsed < 2000) {
                    return;
                  }

                  const hasOnboardSomethingWentWrong =
                    lowText.includes('something went wrong') &&
                    (lowText.includes('please try again') || lowText.includes('try again'));

                  if (!humanReported) {
                    humanReported = true;
                    const errReason = hasOnboardSomethingWentWrong
                      ? 'X onboarding error: Something went wrong'
                      : 'No new page after X email Continue';
                    if (window.BlastAutoBridge && typeof window.BlastAutoBridge.onXHumanVerificationOrError === 'function') {
                      window.BlastAutoBridge.onXHumanVerificationOrError(errReason, cid);
                    }
                  }
                }

                function getBtnText(el) {
                  return (el ? (el.innerText || el.textContent || el.getAttribute('aria-label') || '') : '')
                    .replace(/\s+/g, ' ')
                    .trim();
                }

                function setReactValue(el, val) {
                  if (!el) return false;
                  try {
                    const tag = (el.tagName || '').toUpperCase();
                    const proto = tag === 'SELECT'
                      ? HTMLSelectElement.prototype
                      : (tag === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype);
                    const desc = Object.getOwnPropertyDescriptor(proto, 'value');
                    if (el._valueTracker) {
                      el._valueTracker.setValue(val === '' ? '__blast_prev__' : '');
                    }
                    try { el.focus(); } catch (_) {}
                    if (desc && desc.set) {
                      desc.set.call(el, val);
                    } else {
                      el.value = val;
                    }
                    try {
                      el.dispatchEvent(new InputEvent('input', { bubbles: true, cancelable: true, inputType: 'insertText', data: String(val) }));
                    } catch (_) {
                      el.dispatchEvent(new Event('input', { bubbles: true, cancelable: true }));
                    }
                    el.dispatchEvent(new Event('change', { bubbles: true, cancelable: true }));
                    try {
                      el.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true, cancelable: true, key: '0' }));
                    } catch (_) {}
                    if (tag === 'SELECT') {
                      el.dispatchEvent(new Event('blur', { bubbles: true }));
                    }
                    return true;
                  } catch (_) {
                    return false;
                  }
                }

                function dispatchFullTap(el) {
                  if (!el || !el.isConnected) return false;
                  try {
                    el.scrollIntoView({ block: 'center', behavior: 'instant' });
                  } catch (_) {}
                  try {
                    const r = el.getBoundingClientRect();
                    const cx = Math.round(r.left + r.width / 2);
                    const cy = Math.round(r.top + r.height / 2);
                    const opts = { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy };
                    try { el.dispatchEvent(new PointerEvent('pointerdown', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, opts))); } catch (_) {}
                    try { el.dispatchEvent(new MouseEvent('mousedown', opts)); } catch (_) {}
                    try { el.dispatchEvent(new PointerEvent('pointerup', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, opts))); } catch (_) {}
                    try { el.dispatchEvent(new MouseEvent('mouseup', opts)); } catch (_) {}
                    el.click();
                    return true;
                  } catch (_) {
                    try { el.click(); return true; } catch (__) { return false; }
                  }
                }

                function findClickableByRegex(regex, excludeRegex) {
                  const primary = [...document.querySelectorAll('button, a, div[role="button"], span[role="button"], [role="link"], div[tabindex="0"], span[tabindex="0"], label')];
                  let matches = primary.filter(el => {
                    if (!isVisible(el) || isDisabled(el)) return false;
                    const txt = getBtnText(el);
                    if (!txt || txt.length > 60) return false;
                    if (excludeRegex && excludeRegex.test(txt)) return false;
                    return regex.test(txt);
                  });
                  if (matches.length === 0) {
                    const fallback = [...document.querySelectorAll('span, div')];
                    matches = fallback.filter(el => {
                      if (!isVisible(el) || isDisabled(el)) return false;
                      if (el.children && el.children.length > 2) return false;
                      const txt = getBtnText(el);
                      if (!txt || txt.length > 40) return false;
                      if (excludeRegex && excludeRegex.test(txt)) return false;
                      return regex.test(txt);
                    });
                  }
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => {
                    const aBtn = a.tagName === 'BUTTON' || a.getAttribute('role') === 'button' || a.tagName === 'A' ? 0 : 1;
                    const bBtn = b.tagName === 'BUTTON' || b.getAttribute('role') === 'button' || b.tagName === 'A' ? 0 : 1;
                    if (aBtn !== bBtn) return aBtn - bBtn;
                    return getBtnText(a).length - getBtnText(b).length;
                  });
                  return matches[0];
                }

                function describeInputContext(input) {
                  const parts = [
                    input.getAttribute('aria-label') || '',
                    input.getAttribute('placeholder') || '',
                    input.getAttribute('name') || '',
                    input.getAttribute('autocomplete') || '',
                    input.getAttribute('type') || ''
                  ];
                  if (input.id) {
                    const lbl = document.querySelector('label[for="' + CSS.escape(input.id) + '"]');
                    if (lbl) parts.push(getBtnText(lbl));
                  }
                  const parentLbl = input.closest('label');
                  if (parentLbl) parts.push(getBtnText(parentLbl));
                  const container = input.closest('div')?.parentElement;
                  if (container) {
                    const sibTexts = [...container.querySelectorAll('label, span, div')].slice(0, 6).map(x => getBtnText(x)).filter(t => t.length < 40);
                    parts.push(sibTexts.join(' '));
                  }
                  return parts.join(' ').toLowerCase();
                }

                function visibleInputs() {
                  return [...document.querySelectorAll('input:not([type="hidden"]):not([type="checkbox"]):not([type="radio"])')]
                    .filter(isVisible);
                }

                function visibleSelects() {
                  return [...document.querySelectorAll('select')].filter(isVisible);
                }

                function findInputMatching(matcherFn) {
                  return visibleInputs().find(inp => matcherFn(describeInputContext(inp), inp)) || null;
                }

                function selectDropdownOption(selectEl, matchFn) {
                  if (!selectEl) return false;
                  const opts = [...selectEl.options];
                  const target = opts.find((opt, idx) => !opt.disabled && idx > 0 && matchFn(opt)) ||
                    opts.find(opt => !opt.disabled && opt.value && matchFn(opt));
                  if (!target) return false;
                  if (selectEl.value === target.value) return true;
                  return setReactValue(selectEl, target.value);
                }

                function tryQueueSvgRasterize(svgEl, cacheKey) {
                  try {
                    if (svgQrCache[cacheKey]) return svgQrCache[cacheKey];
                    const r = svgEl.getBoundingClientRect();
                    const w = Math.max(260, Math.round(r.width * 2));
                    const h = Math.max(260, Math.round(r.height * 2));
                    const clone = svgEl.cloneNode(true);
                    if (!clone.getAttribute('xmlns')) clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
                    clone.setAttribute('width', String(w));
                    clone.setAttribute('height', String(h));
                    const xml = new XMLSerializer().serializeToString(clone);
                    const svgUrl = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(xml);
                    const img = new Image();
                    img.onload = function() {
                      try {
                        const tmp = document.createElement('canvas');
                        tmp.width = w + 32;
                        tmp.height = h + 32;
                        const ctx = tmp.getContext('2d');
                        ctx.fillStyle = '#FFFFFF';
                        ctx.fillRect(0, 0, tmp.width, tmp.height);
                        ctx.drawImage(img, 16, 16, w, h);
                        const png = tmp.toDataURL('image/png');
                        if (png && png.startsWith('data:image/png')) {
                          svgQrCache[cacheKey] = png;
                          if (window.__blastXAutoEnabled && typeof window.__blastXRunAutoStep === 'function') {
                            setTimeout(() => { window.__blastXRunAutoStep(); }, 60);
                          }
                        }
                      } catch (_) {}
                    };
                    img.src = svgUrl;
                  } catch (_) {}
                  return '';
                }

                function extractQrPayloadsFromDom() {
                  const payloads = [];
                  const iw = window.innerWidth || document.documentElement.clientWidth || 390;
                  try {
                    const canvases = [...document.querySelectorAll('canvas')].filter(isVisible);
                    for (const c of canvases) {
                      const r = c.getBoundingClientRect();
                      if (r.width >= 60 && r.height >= 60 && Math.abs(r.width - r.height) <= Math.max(40, r.width * 0.25)) {
                        try {
                          const tmp = document.createElement('canvas');
                          tmp.width = (c.width || Math.round(r.width)) + 24;
                          tmp.height = (c.height || Math.round(r.height)) + 24;
                          const ctx = tmp.getContext('2d');
                          ctx.fillStyle = '#FFFFFF';
                          ctx.fillRect(0, 0, tmp.width, tmp.height);
                          ctx.drawImage(c, 12, 12);
                          const url = tmp.toDataURL('image/png');
                          if (url && url.startsWith('data:image/png')) payloads.push(url);
                        } catch (_) {
                          try {
                            const direct = c.toDataURL('image/png');
                            if (direct && direct.startsWith('data:image/png')) payloads.push(direct);
                          } catch (__) {}
                        }
                        payloads.push('VIEW_RECT:' + [r.left, r.top, r.width, r.height, iw].join(','));
                      }
                    }

                    const imgs = [...document.querySelectorAll('img')].filter(isVisible);
                    for (const img of imgs) {
                      const r = img.getBoundingClientRect();
                      if (r.width >= 60 && r.height >= 60 && Math.abs(r.width - r.height) <= Math.max(40, r.width * 0.25)) {
                        const src = img.getAttribute('src') || '';
                        const isRasterDataUrl = /^data:image\/(png|jpeg|jpg|webp|gif|bmp)/i.test(src);
                        try {
                          const tmp = document.createElement('canvas');
                          tmp.width = (img.naturalWidth || Math.round(r.width * (window.devicePixelRatio || 1))) + 24;
                          tmp.height = (img.naturalHeight || Math.round(r.height * (window.devicePixelRatio || 1))) + 24;
                          const ctx = tmp.getContext('2d');
                          ctx.fillStyle = '#FFFFFF';
                          ctx.fillRect(0, 0, tmp.width, tmp.height);
                          ctx.drawImage(img, 12, 12, tmp.width - 24, tmp.height - 24);
                          const dataUrl = tmp.toDataURL('image/png');
                          if (dataUrl && dataUrl.startsWith('data:image/png')) payloads.push(dataUrl);
                        } catch (_) {}
                        if (isRasterDataUrl) {
                          payloads.push(src);
                        }
                        payloads.push('VIEW_RECT:' + [r.left, r.top, r.width, r.height, iw].join(','));
                      }
                    }

                    const svgs = [...document.querySelectorAll('svg')].filter(isVisible).map(svg => {
                      const r = svg.getBoundingClientRect();
                      const primitives = svg.querySelectorAll('rect, path, polygon, circle, use').length;
                      const pathLen = [...svg.querySelectorAll('path')].reduce((acc, p) => acc + ((p.getAttribute('d') || '').length), 0);
                      return { svg, r, score: primitives * 10 + pathLen };
                    }).filter(item =>
                      item.r.width >= 75 && item.r.height >= 75 &&
                      Math.abs(item.r.width - item.r.height) <= Math.max(35, item.r.width * 0.2)
                    ).sort((a, b) => b.score - a.score);

                    for (let idx = 0; idx < svgs.length; idx++) {
                      const { svg, r, score } = svgs[idx];
                      const cacheKey = 'svg_' + idx + '_' + Math.round(r.width) + '_' + score;
                      const cachedPng = tryQueueSvgRasterize(svg, cacheKey);
                      if (cachedPng) payloads.push(cachedPng);
                      payloads.push('VIEW_RECT:' + [r.left, r.top, r.width, r.height, iw].join(','));
                    }
                  } catch (_) {}
                  return payloads;
                }

                function tryCaptureDirect2faKey(bodyText, cid, lowText) {
                  if (!window.BlastAutoBridge || typeof window.BlastAutoBridge.saveManualX2faKeyAndGenerateTotp !== 'function') {
                    return false;
                  }
                  const otpAuthSelectors = [
                    'a[href^="otpauth://"]',
                    '[data-clipboard-text*="otpauth://"]',
                    'input[value*="otpauth://"]',
                    'textarea'
                  ];
                  for (const sel of otpAuthSelectors) {
                    const els = document.querySelectorAll(sel);
                    for (const el of els) {
                      const raw = el.getAttribute('href') || el.getAttribute('data-clipboard-text') || el.value || el.innerText || '';
                      if (raw.toLowerCase().includes('otpauth://') && window.BlastAutoBridge.saveManualX2faKeyAndGenerateTotp(raw, cid)) {
                        return true;
                      }
                    }
                  }

                  const explicitKeyNodes = [...document.querySelectorAll('code, pre, input, textarea, [data-clipboard-text]')];
                  for (const el of explicitKeyNodes) {
                    if (!isVisible(el) && el.tagName !== 'INPUT') continue;
                    const txt = (el.getAttribute('data-clipboard-text') || el.value || el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                    if (!txt || txt.length < 16 || txt.length > 96) continue;
                    const groupedExact = txt.match(/^([A-Za-z2-7]{4}(?:[\s-]+[A-Za-z2-7]{4}){3,7})$/);
                    if (groupedExact) {
                      const cand = groupedExact[1];
                      if ((/[2-7]/.test(cand) || cand === cand.toUpperCase()) &&
                        window.BlastAutoBridge.saveManualX2faKeyAndGenerateTotp(cand, cid)) {
                        return true;
                      }
                    }
                    const singleExact = txt.match(/^([A-Za-z2-7]{16,32})$/);
                    if (singleExact && window.BlastAutoBridge.saveManualX2faKeyAndGenerateTotp(singleExact[1], cid)) {
                      return true;
                    }
                  }

                  const genericKeyNodes = [...document.querySelectorAll('strong, b, [data-testid], span, div, p')];
                  for (const el of genericKeyNodes) {
                    if (!isVisible(el)) continue;
                    if (el.children && el.children.length > 1) continue;
                    const txt = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                    if (!txt || txt.length < 16 || txt.length > 96) continue;
                    const groupedStrict = txt.match(/^([A-Z2-7]{4}(?:[\s-]+[A-Z2-7]{4}){3,7})$/);
                    if (groupedStrict && window.BlastAutoBridge.saveManualX2faKeyAndGenerateTotp(groupedStrict[1], cid)) {
                      return true;
                    }
                    const singleStrict = txt.match(/^([A-Z2-7]{16,32})$/);
                    if (singleStrict && window.BlastAutoBridge.saveManualX2faKeyAndGenerateTotp(singleStrict[1], cid)) {
                      return true;
                    }
                  }

                  const isExplicitManualScreen = cantScanClickedAt > 0 ||
                    lowText.includes('enter this key') ||
                    lowText.includes('secret key') ||
                    lowText.includes('enter this code');
                  if (isExplicitManualScreen) {
                    const lines = String(bodyText || '').split(/\r?\n/);
                    for (const rawLine of lines) {
                      const line = rawLine.replace(/\s+/g, ' ').trim();
                      if (!line || line.length < 16 || line.length > 96) continue;
                      const groupedLine = line.match(/^([A-Z2-7]{4}(?:[\s-]+[A-Z2-7]{4}){3,7})$/);
                      if (groupedLine && window.BlastAutoBridge.saveManualX2faKeyAndGenerateTotp(groupedLine[1], cid)) {
                        return true;
                      }
                      const singleLine = line.match(/^([A-Z2-7]{16,32})$/);
                      if (singleLine && window.BlastAutoBridge.saveManualX2faKeyAndGenerateTotp(singleLine[1], cid)) {
                        return true;
                      }
                    }
                  }
                  return false;
                }

                function computeXPageKey(lowText, href) {
                  const path = (location.pathname || '').toLowerCase();
                  if (lowText.includes("all set") || lowText.includes("you're all set") || lowText.includes("you’re all set") || lowText.includes('two-factor authentication is now on')) return 'x_2fa_done:' + path;
                  if (lowText.includes('protect your account') || lowText.includes('just two steps')) return 'x_2fa_protect:' + path;
                  if (lowText.includes('enter the confirmation code') || lowText.includes('authentication app generates')) return 'x_2fa_totp:' + path;
                  if (lowText.includes('link your app') || lowText.includes('link an authentication app') || lowText.includes('scan the qr') || lowText.includes('enter this key') || lowText.includes('secret key')) return 'x_2fa_qr:' + path;
                  if (lowText.includes("verify it's you") || lowText.includes("verify it’s you")) return 'x_2fa_verify:' + path;
                  if (lowText.includes('we sent you a code') || lowText.includes('enter it below to verify') || lowText.includes('verification code')) return 'x_otp:' + path;
                  if (lowText.includes('privacy preferences') || lowText.includes('customize your experience')) return 'x_privacy:' + path;
                  if (lowText.includes('set up your account')) return 'x_setup_account:' + path;
                  if (lowText.includes("when's your birthday") || lowText.includes("when’s your birthday")) return 'x_dob:' + path;
                  if (lowText.includes("see what's happening") || lowText.includes("see what’s happening")) return 'x_email:' + path;
                  if (lowText.includes('sign in to x') || lowText.includes('happening now')) return 'x_landing:' + path;
                  if (href.includes('login_verification')) return 'x_2fa_settings:' + path;
                  const snippet = (lowText || '').replace(/\d+/g, '').replace(/\s+/g, ' ').trim().slice(0, 48);
                  return 'x_other:' + path + ':' + snippet;
                }

                let stepRunning = false;
                window.__blastXRunAutoStep = function() {
                  if (!window.__blastXAutoEnabled || stepRunning) return;
                  stepRunning = true;
                  try {
                    const st = readState();
                    if (!st || !st.xAutoEnabled || !st.xEmail) return;
                    if (st.xPhase === 'SEND_MMX_2FA_AND_COOKIES' || st.xPhase === 'WAIT_MMX_CREDS' || st.xPhase === 'WAIT_TAKSLY_EMAIL') {
                      return;
                    }
                    const cid = typeof st.xCycleId === 'number' ? st.xCycleId : 0;
                    if (cid !== activeCycleId) {
                      resetCycleState(cid);
                    }
                    try {
                      if (sessionStorage.getItem('__blastXBrowserDoneCycle') === String(cid)) {
                        window.__blastXBrowserDone = true;
                      }
                    } catch (_) {}
                    if (window.__blastXBrowserDone) return;

                    const now = Date.now();
                    const href = (window.location.href || '').toLowerCase();
                    const bodyText = (document.body ? (document.body.innerText || '') : '');
                    const lowText = bodyText.toLowerCase();
                    try {
                      const xKey = computeXPageKey(lowText, href);
                      if (xKey && xKey !== lastReportedXPageKey) {
                        lastReportedXPageKey = xKey;
                        if (window.BlastAutoBridge && typeof window.BlastAutoBridge.reportXPageKey === 'function') {
                          window.BlastAutoBridge.reportXPageKey(xKey);
                        }
                      }
                    } catch (_) {}

                    if (lowText.includes('something went wrong') && lowText.includes('try reloading')) {
                      const retryBtn = findClickableByRegex(/^retry$|^reload$/i);
                      if (retryBtn) dispatchFullTap(retryBtn);
                      return;
                    }

                    const isLoginVerificationUrl = href.includes('login_verification');
                    const is2faEnrollment = href.includes('two-fa') ||
                      href.includes('two_fa') ||
                      href.includes('two-factor') ||
                      href.includes('enrollment') ||
                      lowText.includes("verify it's you") ||
                      lowText.includes('verify it’s you') ||
                      lowText.includes('protect your account') ||
                      lowText.includes('just two steps') ||
                      lowText.includes('enter the confirmation code') ||
                      lowText.includes('authentication app generates') ||
                      lowText.includes('link your app') ||
                      lowText.includes('link an authentication app') ||
                      lowText.includes('scan the qr') ||
                      lowText.includes('two-factor authentication');

                    // Human verification / Arkose captcha / Confirm you're a human check -> full reset from beginning
                    const vh = window.innerHeight || document.documentElement.clientHeight || 900;
                    const hasVisibleCaptchaIframe = [...document.querySelectorAll('iframe')].some(f => {
                      if (!isVisible(f)) return false;
                      const src = (f.getAttribute('src') || f.getAttribute('title') || '').toLowerCase();
                      const isCaptchaVendor = src.includes('arkoselabs') || src.includes('funcaptcha') ||
                        src.includes('captcha') || src.includes('recaptcha') || src.includes('hcaptcha') ||
                        src.includes('challenges.cloudflare') || src.includes('challenge');
                      if (!isCaptchaVendor) return false;
                      const r = f.getBoundingClientRect();
                      return r.width >= 80 && r.height >= 80 && r.bottom > 0 && r.top < vh;
                    });
                    const explicitHumanPrompt =
                      /(?:continue|confirm|verify|prove)[\s,]+you(?:'|’|\s+a)?re\s+(?:a\s+)?human/i.test(lowText) ||
                      lowText.includes("you're human") ||
                      lowText.includes('you’re human') ||
                      lowText.includes("you're a human") ||
                      lowText.includes('you’re a human') ||
                      lowText.includes('you are human') ||
                      lowText.includes('you are a human') ||
                      lowText.includes("confirm you're human") ||
                      lowText.includes('confirm you’re human') ||
                      lowText.includes('confirm you are human') ||
                      lowText.includes("confirm you're a human") ||
                      lowText.includes('confirm you’re a human') ||
                      lowText.includes('confirm you are a human') ||
                      lowText.includes("verify you're human") ||
                      lowText.includes('verify you’re human') ||
                      lowText.includes('verify you are human') ||
                      lowText.includes("prove you're human") ||
                      lowText.includes('prove you are human') ||
                      lowText.includes("verify that you're a real person") ||
                      lowText.includes('verify that you’re a real person') ||
                      lowText.includes('confirm with face') ||
                      lowText.includes('before signing into x, we need to verify') ||
                      lowText.includes('are you a robot') ||
                      lowText.includes('pass this challenge') ||
                      lowText.includes('authenticate your account') ||
                      (lowText.includes('start puzzle') && lowText.includes('verify')) ||
                      (href.includes('/account/access') && (lowText.includes('human') || lowText.includes('authenticate') || hasVisibleCaptchaIframe));
                    const isHumanVerificationScreen = explicitHumanPrompt || (!isLoginVerificationUrl && !is2faEnrollment && hasVisibleCaptchaIframe);
                    if (isHumanVerificationScreen) {
                      if (!humanReported) {
                        humanReported = true;
                        if (window.BlastAutoBridge && typeof window.BlastAutoBridge.onXHumanVerificationOrError === 'function') {
                          window.BlastAutoBridge.onXHumanVerificationOrError("Confirm you're a human verification", cid);
                        }
                      }
                      return;
                    }

                    // 1. Two-Factor Enrollment Flow & Settings
                    if (isLoginVerificationUrl || is2faEnrollment) {
                      reportXAccountCreatedOnce(cid);

                      // 1a. Final "Done" screen ("You're all set")
                      if (st.x2faKey && (lowText.includes("all set") || lowText.includes("you're all set") || lowText.includes("you’re all set") || lowText.includes("backup code") || lowText.includes("two-factor authentication is now on"))) {
                        const doneBtn = findClickableByRegex(/^done$|^got it$|^finish$/i);
                        if (doneBtn && now - doneClickedAt > 1800) {
                          doneClickedAt = now;
                          dispatchFullTap(doneBtn);
                          if (!completedReported) {
                            completedReported = true;
                            window.__blastXBrowserDone = true;
                            try { sessionStorage.setItem('__blastXBrowserDoneCycle', String(cid)); } catch (_) {}
                            setTimeout(() => {
                              try {
                                if (window.BlastAutoBridge && typeof window.BlastAutoBridge.onX2faDoneAndCaptureCookies === 'function') {
                                  window.BlastAutoBridge.onX2faDoneAndCaptureCookies(cid);
                                }
                              } catch (_) {}
                            }, 900);
                          }
                          return;
                        }
                      }

                      // 1b. Password confirmation prompt if X asks for password before/during 2FA setup
                      const pwdConfirmInput = findInputMatching((ctx, inp) => inp.type === 'password');
                      if (pwdConfirmInput && st.xPassword) {
                        if ((pwdConfirmInput.value || '') !== st.xPassword) {
                          setReactValue(pwdConfirmInput, st.xPassword);
                        }
                        const pwdBtn = findClickableByRegex(/^confirm$|^next$|^verify$|^submit$|^log\s*in$/i);
                        if (pwdBtn && (pwdConfirmInput.value || '') === st.xPassword && now - pwdConfirmClickedAt > 1800) {
                          pwdConfirmClickedAt = now;
                          dispatchFullTap(pwdBtn);
                        }
                        return;
                      }

                      // 1c. "Protect your account in just two steps" -> click "Get started"
                      const getStartedBtn = findClickableByRegex(/^get\s*started$/i);
                      const isProtectAccountScreen = !!getStartedBtn ||
                        lowText.includes('protect your account') ||
                        lowText.includes('just two steps');
                      if (isProtectAccountScreen) {
                        if (getStartedBtn && now - getStartedClickedAt > 1800) {
                          getStartedClickedAt = now;
                          dispatchFullTap(getStartedBtn);
                        }
                        return;
                      }

                      // 1d. "Enter the confirmation code" screen
                      const isEnterConfirmationCodeScreen =
                        lowText.includes('enter the confirmation code') ||
                        lowText.includes('authentication app generates') ||
                        (lowText.includes('confirmation code') && lowText.includes('authentication app'));
                      if (isEnterConfirmationCodeScreen) {
                        if (!st.x2faKey) {
                          // Never enter anything without 2FA key; go back to QR / key screen first
                          const linkBackBtn = findClickableByRegex(/link\s*the\s*app/i) ||
                            findClickableByRegex(/^back$/i) ||
                            document.querySelector('[aria-label="Back"], [data-testid="app-bar-back"]');
                          if (linkBackBtn && now - backToLinkClickedAt > 2000) {
                            backToLinkClickedAt = now;
                            dispatchFullTap(linkBackBtn);
                          }
                          return;
                        }
                        const totpInput = findInputMatching((ctx, inp) =>
                          inp.type === 'text' || inp.type === 'tel' || inp.type === 'number' || ctx.includes('code')
                        );
                        if (totpInput) {
                          const curVal = (totpInput.value || '').trim();
                          if ((!/^[0-9]{6}$/.test(curVal) || now - totpSubmittedAt > 30000) && now - totpSubmittedAt > 2500) {
                            const freshTotp = (window.BlastAutoBridge && typeof window.BlastAutoBridge.getFreshXTotpCode === 'function')
                              ? window.BlastAutoBridge.getFreshXTotpCode()
                              : '';
                            if (/^[0-9]{6}$/.test(freshTotp)) {
                              totpSubmittedAt = now;
                              setReactValue(totpInput, freshTotp);
                              setTimeout(() => {
                                const confirmBtn = findClickableByRegex(/^confirm$|^next$|^verify$|^continue$/i);
                                if (confirmBtn) dispatchFullTap(confirmBtn);
                              }, 450);
                            }
                            return;
                          }
                          const confirmBtn = findClickableByRegex(/^confirm$|^next$|^verify$|^continue$/i);
                          if (confirmBtn && /^[0-9]{6}$/.test(curVal) && now - totpSubmittedAt > 1200) {
                            totpSubmittedAt = now;
                            dispatchFullTap(confirmBtn);
                          }
                        }
                        return;
                      }

                      // 1e. QR code or Manual Key screen ("Link your app" / "Scan the QR code" / "Enter this key" / "Can't scan")
                      const cantScanBtn = findClickableByRegex(/can['’]?t scan|unable to scan|enter key/i);
                      const hasOtpAuthLink = !!document.querySelector('a[href^="otpauth://"], [data-clipboard-text*="otpauth://"]');
                      const isQrOrManualKeyScreen =
                        lowText.includes('link your app') ||
                        lowText.includes('link an authentication app') ||
                        lowText.includes('scan the qr') ||
                        (lowText.includes('qr code') && !lowText.includes('two-factor authentication')) ||
                        lowText.includes('enter this key') ||
                        (lowText.includes('enter this code') && !lowText.includes('confirmation code')) ||
                        lowText.includes('secret key') ||
                        !!cantScanBtn ||
                        hasOtpAuthLink ||
                        (!isLoginVerificationUrl && cantScanClickedAt > 0 && !st.x2faKey && visibleInputs().length === 0);
                      if (isQrOrManualKeyScreen) {
                        if (st.x2faKey) {
                          const nextBtn = findClickableByRegex(/^next$|^continue$/i);
                          if (nextBtn && now - qrNextClickedAt > 1600) {
                            qrNextClickedAt = now;
                            dispatchFullTap(nextBtn);
                          }
                          return;
                        }
                        if (now - qrCaptureAttemptAt > 900) {
                          qrCaptureAttemptAt = now;
                          if (tryCaptureDirect2faKey(bodyText, cid, lowText)) {
                            setTimeout(() => { window.__blastXRunAutoStep(); }, 300);
                            return;
                          }
                          const qrPayloads = extractQrPayloadsFromDom();
                          if (qrPayloads.length > 0 && window.BlastAutoBridge && typeof window.BlastAutoBridge.decodeXQrAndGenerateTotp === 'function') {
                            for (const qrPayload of qrPayloads) {
                              if (window.BlastAutoBridge.decodeXQrAndGenerateTotp(qrPayload, cid)) {
                                setTimeout(() => { window.__blastXRunAutoStep(); }, 300);
                                return;
                              }
                            }
                          }
                          if (cantScanBtn && now - cantScanClickedAt > 2500) {
                            cantScanClickedAt = now;
                            dispatchFullTap(cantScanBtn);
                          }
                        }
                        return;
                      }

                      // 1f. TOTP 6-digit confirmation fallback (after x2faKey captured)
                      if (st.x2faKey && !isLoginVerificationUrl) {
                        const codeInput = findInputMatching((ctx, inp) =>
                          inp.type === 'text' || inp.type === 'tel' || inp.type === 'number' || ctx.includes('code')
                        );
                        if (codeInput) {
                          const curVal = (codeInput.value || '').trim();
                          if ((!/^[0-9]{6}$/.test(curVal) || now - totpSubmittedAt > 30000) && now - totpSubmittedAt > 2500) {
                            const freshTotp = (window.BlastAutoBridge && typeof window.BlastAutoBridge.getFreshXTotpCode === 'function')
                              ? window.BlastAutoBridge.getFreshXTotpCode()
                              : '';
                            if (/^[0-9]{6}$/.test(freshTotp)) {
                              totpSubmittedAt = now;
                              setReactValue(codeInput, freshTotp);
                              setTimeout(() => {
                                const confirmBtn = findClickableByRegex(/^confirm$|^next$|^verify$|^continue$/i);
                                if (confirmBtn) dispatchFullTap(confirmBtn);
                              }, 450);
                            }
                            return;
                          }
                          const confirmBtn = findClickableByRegex(/^confirm$|^next$|^verify$|^continue$/i);
                          if (confirmBtn && /^[0-9]{6}$/.test(curVal) && now - totpSubmittedAt > 1200) {
                            totpSubmittedAt = now;
                            dispatchFullTap(confirmBtn);
                          }
                          return;
                        }
                      }

                      // 1g. "Verify it's you" -> click "Send code"
                      if (lowText.includes("verify it's you") || lowText.includes("verify it’s you")) {
                        const sendCodeBtn = findClickableByRegex(/^send\s*code$/i);
                        if (sendCodeBtn && now - sendCodeClickedAt > 2500) {
                          sendCodeClickedAt = now;
                          dispatchFullTap(sendCodeBtn);
                        }
                        return;
                      }

                      // 1h. 2FA Email OTP input (only before QR / x2faKey and never on confirmation/protect/QR screens)
                      const has2faEmailCodePrompt =
                        !isLoginVerificationUrl ||
                        lowText.includes('we sent you a code') ||
                        lowText.includes('verification code sent to') ||
                        lowText.includes('enter the verification code');
                      if (has2faEmailCodePrompt && !st.x2faKey) {
                        const otpInput = findInputMatching((ctx, inp) =>
                          ctx.includes('code') || ctx.includes('otp') || inp.type === 'tel' || inp.type === 'number' || inp.type === 'text'
                        ) || visibleInputs()[0] || null;
                        if (otpInput) {
                          const errorMatch = bodyText.match(/(?:incorrect|wrong|invalid|expired|didn'?t match|doesn'?t match|try again|failed|code you entered|please check)[^\n]{0,80}/i);
                          const errSnippet = errorMatch ? errorMatch[0].trim() : '';

                          if (errSnippet && errSnippet !== twoFaLastErrorText && st.xLastFilled2faOtp && now - twoFaOtpReqAt > 3000) {
                            twoFaLastErrorText = errSnippet;
                            setReactValue(otpInput, '');
                            twoFaOtpReqAt = now;
                            if (window.BlastAutoBridge && typeof window.BlastAutoBridge.requestX2faOtp === 'function') {
                              window.BlastAutoBridge.requestX2faOtp(true);
                            }
                            return;
                          }

                          const curOtpVal = (otpInput.value || '').trim();
                          const targetOtp = (st.x2faOtp || '').trim();
                          if (/^[0-9]{6}$/.test(targetOtp) && (targetOtp !== st.xLastFilled2faOtp || curOtpVal !== targetOtp)) {
                            twoFaOtpFilledAt = now;
                            setReactValue(otpInput, targetOtp);
                            if (targetOtp !== st.xLastFilled2faOtp && window.BlastAutoBridge && typeof window.BlastAutoBridge.markX2faOtpFilled === 'function') {
                              window.BlastAutoBridge.markX2faOtpFilled(targetOtp);
                            }
                            setTimeout(() => {
                              const nextBtn = findClickableByRegex(/^confirm$|^next$|^continue$|^verify$|^submit$/i);
                              if (nextBtn) {
                                twoFaConfirmClickedAt = Date.now();
                                dispatchFullTap(nextBtn);
                              }
                            }, 500);
                            return;
                          }

                          if (/^[0-9]{6}$/.test(curOtpVal) && curOtpVal === st.xLastFilled2faOtp) {
                            const nextBtn = findClickableByRegex(/^confirm$|^next$|^continue$|^verify$|^submit$/i);
                            if (nextBtn && now - twoFaConfirmClickedAt > 1800) {
                              twoFaConfirmClickedAt = now;
                              dispatchFullTap(nextBtn);
                              return;
                            }
                          }

                          // If already filled a 2FA code > 15s ago and still stuck on this page, request a fresh retry code
                          if (st.xLastFilled2faOtp && twoFaOtpFilledAt > 0 && now - twoFaOtpFilledAt > 15000 && now - twoFaConfirmClickedAt > 6000 && now - twoFaOtpReqAt > 6000 && st.xPhase !== 'NEED_X_2FA_OTP') {
                            setReactValue(otpInput, '');
                            twoFaOtpReqAt = now;
                            if (window.BlastAutoBridge && typeof window.BlastAutoBridge.requestX2faOtp === 'function') {
                              window.BlastAutoBridge.requestX2faOtp(true);
                            }
                            return;
                          }

                          if (!st.xLastFilled2faOtp && st.xPhase !== 'NEED_X_2FA_OTP' && now - twoFaOtpReqAt > 3500) {
                            twoFaOtpReqAt = now;
                            if (window.BlastAutoBridge && typeof window.BlastAutoBridge.requestX2faOtp === 'function') {
                              window.BlastAutoBridge.requestX2faOtp(false);
                            }
                          }
                          return;
                        }
                      }

                      // 1i. "Two-factor authentication" -> click Authentication app checkbox
                      if (isLoginVerificationUrl) {
                        const checkbox = [...document.querySelectorAll('input[type="checkbox"], [role="checkbox"], [role="switch"]')]
                          .find(el => {
                            if (!isVisible(el)) return false;
                            let cur = el.parentElement;
                            for (let depth = 0; depth < 4 && cur; depth++) {
                              const txt = (cur.innerText || cur.textContent || '').toLowerCase();
                              const hasAuth = txt.includes('authentication app') || txt.includes('authenticator app');
                              const hasOtherOption = txt.includes('text message') || txt.includes('security key');
                              if (hasAuth && !hasOtherOption) return true;
                              cur = cur.parentElement;
                            }
                            return false;
                          });
                        if (checkbox) {
                          const isChecked = checkbox.checked === true || checkbox.getAttribute('aria-checked') === 'true';
                          if (isChecked && st.x2faKey && !completedReported) {
                            completedReported = true;
                            window.__blastXBrowserDone = true;
                            try { sessionStorage.setItem('__blastXBrowserDoneCycle', String(cid)); } catch (_) {}
                            if (window.BlastAutoBridge && typeof window.BlastAutoBridge.onX2faDoneAndCaptureCookies === 'function') {
                              window.BlastAutoBridge.onX2faDoneAndCaptureCookies(cid);
                            }
                            return;
                          }
                          if (!isChecked && now - authAppClickedAt > 2500) {
                            authAppClickedAt = now;
                            dispatchFullTap(checkbox);
                            return;
                          }
                        } else {
                          const authRow = findClickableByRegex(/authentication\s*app|authenticator\s*app/i, /text\s*message|security\s*key/i);
                          if (authRow && now - authAppClickedAt > 2500) {
                            authAppClickedAt = now;
                            dispatchFullTap(authRow);
                            return;
                          }
                        }
                      }
                      return;
                    }

                    // 2. X Onboarding Screens (/i/jf/onboard or x.com/login)

                    // 2a. Birthday screen ("When's your birthday?")
                    const selects = visibleSelects();
                    if (selects.length >= 3 || lowText.includes("when's your birthday") || lowText.includes("when’s your birthday")) {
                      if (selects.length >= 3 && pickedDob) {
                        let monthSel = null, daySel = null, yearSel = null;
                        selects.forEach(s => {
                          const ctx = describeInputContext(s);
                          if (ctx.includes('month')) monthSel = s;
                          else if (ctx.includes('day')) daySel = s;
                          else if (ctx.includes('year')) yearSel = s;
                        });
                        if (!monthSel || !daySel || !yearSel) {
                          monthSel = selects[0];
                          daySel = selects[1];
                          yearSel = selects[2];
                        }
                        const monthName = MONTHS[pickedDob.month - 1].toLowerCase();
                        selectDropdownOption(monthSel, opt => {
                          const t = (opt.textContent || '').trim().toLowerCase();
                          const v = (opt.value || '').trim();
                          return t.startsWith(monthName.slice(0, 3)) || v === String(pickedDob.month) || v === String(pickedDob.month).padStart(2, '0');
                        });
                        selectDropdownOption(daySel, opt => {
                          const t = (opt.textContent || '').trim();
                          const v = (opt.value || '').trim();
                          return t === String(pickedDob.day) || v === String(pickedDob.day) || v === String(pickedDob.day).padStart(2, '0');
                        });
                        selectDropdownOption(yearSel, opt => {
                          const t = (opt.textContent || '').trim();
                          const v = (opt.value || '').trim();
                          return t === String(pickedDob.year) || v === String(pickedDob.year);
                        });
                        const contBtn = findClickableByRegex(/^continue$|^next$/i);
                        if (contBtn && now - dobSubmittedAt > 1800) {
                          dobSubmittedAt = now;
                          dispatchFullTap(contBtn);
                        }
                      }
                      return;
                    }

                    // 2b. "Set up your account" (Name, Username, Password)
                    const pwdInput = findInputMatching((ctx, inp) => inp.type === 'password' || ctx.includes('password'));
                    const userInput = findInputMatching((ctx, inp) => ctx.includes('username') && !ctx.includes('email'));
                    const nameInput = findInputMatching((ctx, inp) =>
                      (ctx.includes('full name') || (ctx.includes('name') && !ctx.includes('username') && !ctx.includes('email'))) &&
                      inp.type !== 'password'
                    );
                    if (lowText.includes('set up your account') || (pwdInput && (userInput || nameInput))) {
                      if (nameInput && (nameInput.value || '').trim() !== pickedFullName) {
                        setReactValue(nameInput, pickedFullName);
                      }
                      if (userInput && st.xUsername && (userInput.value || '').trim().replace(/^@/, '') !== st.xUsername) {
                        setReactValue(userInput, st.xUsername);
                      }
                      if (pwdInput && st.xPassword && (pwdInput.value || '') !== st.xPassword) {
                        setReactValue(pwdInput, st.xPassword);
                      }
                      const nameReady = !nameInput || (nameInput.value || '').trim().length >= 2;
                      const userReady = !userInput || !st.xUsername || (userInput.value || '').trim().replace(/^@/, '') === st.xUsername;
                      const pwdReady = !pwdInput || !st.xPassword || (pwdInput.value || '') === st.xPassword;
                      const contBtn = findClickableByRegex(/^continue$|^next$|^sign up$/i);
                      if (contBtn && nameReady && userReady && pwdReady && now - accountFilledAt > 1800) {
                        accountFilledAt = now;
                        setTimeout(() => {
                          const b = findClickableByRegex(/^continue$|^next$|^sign up$/i);
                          if (b) dispatchFullTap(b);
                        }, 300);
                      }
                      return;
                    }

                    // 2c. "Privacy preferences"
                    if (lowText.includes('privacy preferences') || lowText.includes('customize your experience')) {
                      const contBtn = findClickableByRegex(/^continue$|^next$/i);
                      const isLoadingSpinner = [...document.querySelectorAll('[role="progressbar"], [aria-busy="true"]')].some(isVisible) ||
                        (contBtn && !!(contBtn.querySelector && contBtn.querySelector('[role="progressbar"], [aria-busy="true"]')));
                      if (contBtn && !isLoadingSpinner && now - privacyClickedAt > 2500) {
                        markPrivacyClicked(cid);
                        dispatchFullTap(contBtn);
                      }
                      return;
                    }

                    // 2d. Signup Email Verification Code ("We sent you a code")
                    const isSignupOtpScreen = lowText.includes('we sent you a code') ||
                      lowText.includes('enter it below to verify') ||
                      (lowText.includes('verification code') && !lowText.includes('email or username'));
                    if (isSignupOtpScreen) {
                      const codeInput = findInputMatching((ctx, inp) =>
                        ctx.includes('code') || ctx.includes('otp') || inp.type === 'tel' || inp.type === 'number' || inp.type === 'text'
                      );
                      if (codeInput) {
                        if (/^[0-9]{6}$/.test(st.xSignupOtp || '') && st.xSignupOtp !== st.xLastFilledSignupOtp) {
                          signupOtpFilledAt = now;
                          setReactValue(codeInput, st.xSignupOtp);
                          if (window.BlastAutoBridge && typeof window.BlastAutoBridge.markXSignupOtpFilled === 'function') {
                            window.BlastAutoBridge.markXSignupOtpFilled(st.xSignupOtp);
                          }
                          setTimeout(() => {
                            const nextBtn = findClickableByRegex(/^continue$|^next$|^verify$/i);
                            if (nextBtn) dispatchFullTap(nextBtn);
                          }, 1500);
                          return;
                        }
                        if (!st.xLastFilledSignupOtp && st.xPhase !== 'NEED_X_SIGNUP_OTP' && now - signupOtpReqAt > 3500) {
                          signupOtpReqAt = now;
                          if (window.BlastAutoBridge && typeof window.BlastAutoBridge.requestXSignupOtp === 'function') {
                            window.BlastAutoBridge.requestXSignupOtp();
                          }
                        }
                        return;
                      }
                    }

                    // 3. Post-privacy / post-onboarding completion: wait for the new page to arrive,
                    // then copy cookies and go straight to Master Mine Income X bot (no login_verification redirect / no X 2FA setup).
                    const privAt = getPrivacyClickedAt(cid);
                    const stillOnOnboardingPrompt =
                      lowText.includes('privacy preferences') ||
                      lowText.includes('customize your experience') ||
                      lowText.includes('set up your account') ||
                      lowText.includes("when's your birthday") ||
                      lowText.includes('when’s your birthday') ||
                      lowText.includes('we sent you a code') ||
                      lowText.includes("see what's happening") ||
                      lowText.includes('see what’s happening');
                    const isPostPrivacyPage =
                      !stillOnOnboardingPrompt && (
                        lowText.includes('pick your interests') ||
                        lowText.includes('select 3 topics') ||
                        lowText.includes('what do you want to see') ||
                        lowText.includes('turn on notifications') ||
                        lowText.includes('suggestions for you to follow') ||
                        lowText.includes('follow 1 or more') ||
                        lowText.includes('keep up with the latest') ||
                        (lowText.includes('skip for now') && visibleSelects().length < 3)
                      );
                    const onHomeOrCompletedOnboarding =
                      !stillOnOnboardingPrompt && (
                        isPostPrivacyPage ||
                        href.includes('/home') ||
                        (privAt > 0 && now - privAt > 500) ||
                        (!href.includes('onboard') && !href.includes('login') && accountFilledAt > 0 && now - accountFilledAt > 3500)
                      );
                    if (onHomeOrCompletedOnboarding && !isLoginVerificationUrl) {
                      const hasProgress = [...document.querySelectorAll('[role="progressbar"], [aria-busy="true"]')].some(isVisible);
                      const docReady = !document.readyState || document.readyState === 'complete';
                      const hasRenderedText = bodyText.trim().length >= 20;
                      if (postPrivacyDetectedAt === 0 && docReady && hasRenderedText) {
                        postPrivacyDetectedAt = now;
                      }
                      const settledByDetect = postPrivacyDetectedAt > 0 && now - postPrivacyDetectedAt >= 900;
                      const settledByPriv = privAt > 0 && now - privAt >= 1200;
                      const timedOutWaiting = privAt > 0 && now - privAt > 15000 && docReady;
                      const newPageReady = (docReady && !hasProgress && hasRenderedText && (settledByDetect || settledByPriv)) || timedOutWaiting;
                      if (!newPageReady) {
                        return;
                      }
                      reportXAccountCreatedOnce(cid);
                      if (!completedReported && now - lastCompletedAttemptAt > 4000) {
                        lastCompletedAttemptAt = now;
                        let bridgeAccepted = false;
                        try {
                          if (window.BlastAutoBridge && typeof window.BlastAutoBridge.onX2faDoneAndCaptureCookies === 'function') {
                            const res = window.BlastAutoBridge.onX2faDoneAndCaptureCookies(cid);
                            bridgeAccepted = res !== false;
                          }
                        } catch (_) {}
                        if (bridgeAccepted) {
                          completedReported = true;
                          window.__blastXBrowserDone = true;
                          try { sessionStorage.setItem('__blastXBrowserDoneCycle', String(cid)); } catch (_) {}
                        }
                      }
                      return;
                    }

                    // 2e. "See what's happening" / Email input screen
                    if (emailContinueClickedAt === 0) {
                      try {
                        const savedContAt = parseInt(sessionStorage.getItem('__blastXEmailContAt_' + cid) || '0', 10);
                        if (savedContAt > 0) emailContinueClickedAt = savedContAt;
                      } catch (_) {}
                    }

                    const emailInput = findInputMatching((ctx, inp) =>
                      inp.type === 'email' ||
                      ctx.includes('email or username') ||
                      (ctx.includes('email') && !ctx.includes('code'))
                    );
                    if (emailInput && (lowText.includes("see what's happening") || lowText.includes("see what’s happening") || !lowText.includes('sign in to x'))) {
                      if (emailContinueClickedAt === 0) {
                        if ((emailInput.value || '').trim() !== st.xEmail && now - emailFilledAt > 600) {
                          emailFilledAt = now;
                          emailContinueRetries = 0;
                          emailSomethingWrongCount = 0;
                          emailSomethingWrongAt = 0;
                          setReactValue(emailInput, st.xEmail);
                          return;
                        }

                        const isLoadingSpinner = [...document.querySelectorAll('[role="progressbar"], [aria-busy="true"]')].some(isVisible);
                        if (isLoadingSpinner) {
                          return;
                        }

                        const contBtn = findClickableByRegex(/^continue$|^next$/i);
                        if (contBtn && (emailInput.value || '').trim() === st.xEmail && now - emailFilledAt > 250) {
                          emailContinueRetries = 1;
                          emailContinueClickedAt = now;
                          emailContinueSawLoading = false;
                          emailContinueSettledAt = 0;
                          emailContinueBtnRef = contBtn;
                          try { sessionStorage.setItem('__blastXEmailContAt_' + cid, String(now)); } catch (_) {}
                          dispatchFullTap(contBtn);
                        }
                        return;
                      }

                      // Continue was already clicked: let Continue button finish loading completely,
                      // then wait 2s after it becomes steady before retrying in a new browser.
                      checkEmailContinueWaitOrRetry(now, cid, lowText);
                      return;
                    }

                    // If Continue was clicked once and emailInput disappeared (e.g. loading overlay) without reaching a new step
                    if (emailContinueClickedAt > 0 &&
                      dobSubmittedAt === 0 &&
                      accountFilledAt === 0 &&
                      privacyClickedAt === 0 &&
                      privAt === 0 &&
                      !isPostPrivacyPage &&
                      signupOtpReqAt === 0 &&
                      signupOtpFilledAt === 0 &&
                      loginVerificationNavAt === 0) {
                      checkEmailContinueWaitOrRetry(now, cid, lowText);
                      return;
                    }

                    // 2f. If landed on "Sign in to X" first, click "Sign up" or "Create account"
                    if ((lowText.includes('sign in to x') || lowText.includes('happening now')) && !emailInput && !pwdInput) {
                      const signUpLink = findClickableByRegex(/^sign\s*up$|^create\s*account$/i);
                      if (signUpLink && now - lastCreateAccClickAt > 2500) {
                        lastCreateAccClickAt = now;
                        dispatchFullTap(signUpLink);
                        return;
                      }
                    }
                  } finally {
                    stepRunning = false;
                  }
                };

                if (!window.__blastXObserverInstalled) {
                  window.__blastXObserverInstalled = true;
                  try {
                    const obs = new MutationObserver(() => {
                      if (window.__blastXAutoEnabled && typeof window.__blastXRunAutoStep === 'function') {
                        window.__blastXRunAutoStep();
                      }
                    });
                    if (document.documentElement) {
                      obs.observe(document.documentElement, { childList: true, subtree: true, attributes: true });
                    }
                  } catch (_) {}
                  setInterval(() => {
                    if (window.__blastXAutoEnabled && typeof window.__blastXRunAutoStep === 'function') {
                      window.__blastXRunAutoStep();
                    }
                  }, 350);
                }

                if (window.__blastXAutoEnabled) {
                  setTimeout(() => { window.__blastXRunAutoStep(); }, 350);
                }
              } catch (_) {}
            })();
        """.trimIndent()
    }
}
