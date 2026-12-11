package com.example.browser

object TelegramAutomationScript {

    fun buildInstallScript(initialStateJson: String): String {
        val escapedJson = initialStateJson
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\n", "\\n")
            .replace("\r", "")

        return """
            (function() {
              try {
                if (typeof window.__tgRunToken !== 'number') {
                  window.__tgRunToken = 0;
                }
                if (typeof window.__tgBusy !== 'boolean') {
                  window.__tgBusy = false;
                }
                if (typeof window.__tgLastCycleId !== 'number') {
                  window.__tgLastCycleId = -1;
                }
                if (typeof window.__tgLastEmailRefreshNonce !== 'number') {
                  window.__tgLastEmailRefreshNonce = 0;
                }

                if (typeof window.__tgLastXCycleId !== 'number') {
                  window.__tgLastXCycleId = -1;
                }
                if (typeof window.__tgLastXRetryNonce !== 'number') {
                  window.__tgLastXRetryNonce = -1;
                }
                if (typeof window.__tgLastXPhase !== 'string') {
                  window.__tgLastXPhase = '';
                }

                window.__tgSyncBridgeState = function(rawJson) {
                  try {
                    const parsed = typeof rawJson === 'string' ? JSON.parse(rawJson) : rawJson;
                    window.__tgBridgeState = parsed || { autoEnabled: false, phase: 'IDLE', cycleId: 0, xAutoEnabled: false, xPhase: 'IDLE', xCycleId: 0 };
                    window.__tgAutoEnabled = !!window.__tgBridgeState.autoEnabled;
                    window.__tgXAutoEnabled = !!window.__tgBridgeState.xAutoEnabled;
                    if (!window.__tgAutoEnabled && !window.__tgXAutoEnabled) {
                      window.__tgRunToken++;
                      window.__tgBusy = false;
                    } else if (window.__tgAutoEnabled) {
                      const cid = typeof window.__tgBridgeState.cycleId === 'number' ? window.__tgBridgeState.cycleId : 0;
                      const refreshNonce = typeof window.__tgBridgeState.igEmailRefreshNonce === 'number' ? window.__tgBridgeState.igEmailRefreshNonce : 0;
                      if ((window.__tgBridgeState.phase === 'RUNNING_TASKL1' && cid !== window.__tgLastCycleId) ||
                          (window.__tgBridgeState.phase === 'REFRESH_PAYGO_EMAIL' && refreshNonce !== window.__tgLastEmailRefreshNonce)) {
                        window.__tgRunToken++;
                        window.__tgBusy = false;
                      }
                      if (typeof window.__tgCheckAndDispatch === 'function') {
                        window.__tgCheckAndDispatch();
                      }
                    } else if (window.__tgXAutoEnabled) {
                      const xCid = typeof window.__tgBridgeState.xCycleId === 'number' ? window.__tgBridgeState.xCycleId : 0;
                      const xRetry = typeof window.__tgBridgeState.x2faOtpRetryNonce === 'number' ? window.__tgBridgeState.x2faOtpRetryNonce : 0;
                      const xPh = window.__tgBridgeState.xPhase || 'IDLE';
                      if ((xPh === 'WAIT_MMX_CREDS' && xCid !== window.__tgLastXCycleId) ||
                          (xPh === 'X_SIGNUP' && xCid !== window.__tgLastXCycleId) ||
                          (xPh === 'NEED_X_2FA_OTP' && xRetry !== window.__tgLastXRetryNonce) ||
                          (xPh === 'SEND_MMX_2FA_AND_COOKIES' && window.__tgLastXPhase !== 'SEND_MMX_2FA_AND_COOKIES')) {
                        window.__tgRunToken++;
                        window.__tgBusy = false;
                        if (xPh === 'X_SIGNUP') {
                          window.__tgLastXCycleId = xCid;
                          window.__tgLastXRetryNonce = -1;
                          window.__tgLastXPhase = 'X_SIGNUP';
                        }
                      }
                      if ((xPh === 'NEED_X_2FA_OTP' || xPh === 'NEED_X_SIGNUP_OTP') && typeof window.__tgScanXOtpNow === 'function') {
                        window.__tgScanXOtpNow();
                      }
                      if (typeof window.__tgCheckAndDispatch === 'function') {
                        window.__tgCheckAndDispatch();
                      }
                    }
                  } catch (_) {}
                };

                window.__tgSyncBridgeState('$escapedJson');

                if (window.__tgVaultAutomationInstalled) {
                  return;
                }
                window.__tgVaultAutomationInstalled = true;

                const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

                function readBridgeState() {
                  try {
                    if (window.AndroidTgBridge && typeof window.AndroidTgBridge.getStateJson === 'function') {
                      const raw = window.AndroidTgBridge.getStateJson();
                      if (raw) {
                        window.__tgBridgeState = JSON.parse(raw);
                        window.__tgAutoEnabled = !!window.__tgBridgeState.autoEnabled;
                        window.__tgXAutoEnabled = !!window.__tgBridgeState.xAutoEnabled;
                      }
                    }
                  } catch (_) {}
                  return window.__tgBridgeState || { autoEnabled: false, phase: 'IDLE', xAutoEnabled: false, xPhase: 'IDLE' };
                }

                function logTg(msg, level) {
                  try {
                    if (window.AndroidTgBridge && typeof window.AndroidTgBridge.logEvent === 'function') {
                      window.AndroidTgBridge.logEvent(String(msg), String(level || 'INFO'));
                    }
                  } catch (_) {}
                }

                function isAutoActive(myToken) {
                  const st = readBridgeState();
                  if (!st.autoEnabled) return false;
                  if (typeof myToken === 'number' && myToken !== window.__tgRunToken) return false;
                  return true;
                }

                function isXAutoActive(myToken) {
                  const st = readBridgeState();
                  if (!st.xAutoEnabled) return false;
                  if (typeof myToken === 'number' && myToken !== window.__tgRunToken) return false;
                  return true;
                }

                function isAnyAutoActive(myToken) {
                  const st = readBridgeState();
                  if (!st.autoEnabled && !st.xAutoEnabled) return false;
                  if (typeof myToken === 'number' && myToken !== window.__tgRunToken) return false;
                  return true;
                }

                function getActiveChatContainer() {
                  const chats = [...document.querySelectorAll('.chat.active')].filter(c => {
                    if (!c.isConnected) return false;
                    const st = getComputedStyle(c);
                    if (st.display === 'none' || st.visibility === 'hidden' || parseFloat(st.opacity) === 0) return false;
                    const r = c.getBoundingClientRect();
                    return r.width > 40 && r.height > 40 && r.right > 0 && r.left < (window.innerWidth || 500);
                  });
                  if (chats.length > 0) return chats[chats.length - 1];
                  const fallback = [...document.querySelectorAll('#column-center .chat, .chats-container .chat')].filter(c => {
                    if (!c.isConnected) return false;
                    const st = getComputedStyle(c);
                    if (st.display === 'none' || st.visibility === 'hidden') return false;
                    const r = c.getBoundingClientRect();
                    return r.width > 40 && r.height > 40 && r.right > 10 && r.left < (window.innerWidth || 500);
                  });
                  if (fallback.length > 0) return fallback[fallback.length - 1];
                  return document.querySelector('.chat.active') || document.querySelector('#column-center .chat');
                }

                function isRealTelegramButton(el) {
                  if (!el || !el.isConnected || !el.getClientRects().length) return false;
                  if (el.closest('.is-out')) return false;
                  if (
                    el.closest('.chat-input-control') ||
                    el.classList.contains('chat-input-control-button') ||
                    el.closest('.bot-commands, .btn-menu, .menu-wrapper, .autocomplete-helper, .topbar, .sidebar-left')
                  ) {
                    return false;
                  }
                  const activeChat = getActiveChatContainer();
                  const elChat = el.closest('.chat');
                  if (activeChat && elChat && elChat !== activeChat) {
                    return false;
                  }
                  const style = getComputedStyle(el);
                  if (
                    style.display === 'none' ||
                    style.visibility === 'hidden' ||
                    style.pointerEvents === 'none' ||
                    parseFloat(style.opacity) === 0
                  ) {
                    return false;
                  }
                  const rect = el.getBoundingClientRect();
                  if (rect.width <= 0 || rect.height <= 0) return false;
                  if (rect.right <= -4 || rect.left >= (window.innerWidth || 500) + 4) return false;

                  const text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                  if (text.startsWith('/')) return false;

                  return !!(
                    el.classList.contains('reply-markup-button') ||
                    el.closest('.reply-markup') ||
                    el.closest('.reply-keyboard') ||
                    el.closest('.InlineButtons') ||
                    el.closest('.ReplyKeyboard')
                  );
                }

                function isRealTelegramButtonF2(el) {
                  if (!el || !el.isConnected || !el.getClientRects().length) return false;
                  if (el.closest('.is-out')) return false;
                  return !!(
                    el.classList.contains('reply-markup-button') ||
                    el.closest('.reply-markup') ||
                    el.closest('.reply-keyboard') ||
                    el.tagName.toLowerCase() === 'button'
                  );
                }

                function getChatSnapshotCount() {
                  const bubbles = document.querySelectorAll('.bubble, .message, [data-mid]');
                  const chatContainer = document.querySelector('.bubbles-inner, .messages-container, .chat-history, [class*="bubbles"]');
                  const chatTextLen = (chatContainer ? chatContainer.innerText : document.body.innerText || '').length;
                  return bubbles.length + ':' + chatTextLen;
                }

                function getChatAreaText() {
                  const bubbles = [...document.querySelectorAll('.bubble, .message, [data-mid]')];
                  if (bubbles.length > 0) {
                    return bubbles.map(b => b.innerText || b.textContent || '').join('\n');
                  }
                  const chatContainer = document.querySelector('.bubbles-inner, .messages-container, .chat-history, [class*="bubbles"]');
                  return (chatContainer ? chatContainer.innerText : document.body.innerText) || '';
                }

                function extractSixDigitCodesFromText(text) {
                  if (!text) return [];
                  const cleaned = String(text)
                    .replace(/[\u200B-\u200F\uFEFF\u00AD]/g, '')
                    .replace(/\u00A0/g, ' ');
                  const reOtp = /(?:^|[^0-9])([0-9]{6})(?=$|[^0-9])/g;
                  return [...cleaned.matchAll(reOtp)].map(m => m[1].trim());
                }

                function getButtonTextWithEmoji(el) {
                  if (!el) return '';
                  let out = '';
                  const walk = (node) => {
                    if (!node) return;
                    if (node.nodeType === 3) {
                      out += node.nodeValue || '';
                    } else if (node.nodeType === 1) {
                      if (node.tagName === 'IMG') {
                        const alt = node.getAttribute('alt') || '';
                        if (alt) out += alt;
                      } else {
                        const children = node.childNodes;
                        for (let i = 0; i < children.length; i++) walk(children[i]);
                      }
                    }
                  };
                  walk(el);
                  return (out || el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                }

                async function waitForMessageDelivery(timeoutMs, myToken) {
                  const startTime = Date.now();
                  while (Date.now() - startTime < timeoutMs) {
                    if (!isAnyAutoActive(myToken)) return false;
                    const outBubbles = document.querySelectorAll('.bubble.is-out, .message.is-out, [class*="is-out"]');
                    if (outBubbles.length > 0) {
                      const latestBubble = outBubbles[outBubbles.length - 1];
                      const text = latestBubble.innerText || latestBubble.textContent || '';
                      if (text.includes('/start') || text.includes('ZCWW') || text.length < 4096) {
                        const hasClock = latestBubble.querySelector('.icon-message-clock, [class*="clock"], [class*="pending"]');
                        const hasCheck = latestBubble.querySelector('.icon-message-check, [class*="check"], [class*="status"]');
                        if (hasCheck || !hasClock) {
                          await sleep(300);
                          return true;
                        }
                      }
                    }
                    await sleep(300);
                  }
                  return true;
                }

                function getActiveIncomingBubbles() {
                  const scope = getActiveChatContainer() || document;
                  return [...scope.querySelectorAll('.bubble:not(.is-out)')].filter(b =>
                    b.isConnected && !b.classList.contains('service') && !b.classList.contains('is-date')
                  );
                }

                function isInRecentBubblesOrKeyboard(el, bubbleCount = 3) {
                  if (!el) return false;
                  if (el.closest('.reply-keyboard, .ReplyKeyboard, .chat-input, .chat-input-wrapper')) return true;
                  const incoming = getActiveIncomingBubbles();
                  if (incoming.length === 0) return !el.closest('.bubble.is-out');
                  const recent = incoming.slice(-bubbleCount);
                  return recent.some(b => b.contains(el));
                }

                function findTasksButton() {
                  const elements = document.querySelectorAll('button, div[role="button"], .reply-markup-button');
                  const matches = [...elements].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 4)) return false;
                    const text = getButtonTextWithEmoji(el);
                    if (/twitter|facebook|tiktok|insta/i.test(text)) return false;
                    return /\btasks?\b/i.test(text);
                  });
                  matches.sort((a, b) =>
                    (a.getBoundingClientRect().width * a.getBoundingClientRect().height) -
                    (b.getBoundingClientRect().width * b.getBoundingClientRect().height)
                  );
                  return matches[0] || null;
                }

                function findCancelButton() {
                  const elements = document.querySelectorAll('button, div[role="button"], .reply-markup-button');
                  const matches = [...elements].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 2)) return false;
                    const text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                    return /cancel/i.test(text);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function findReturnToMainMenuButton() {
                  const elements = document.querySelectorAll('button, div[role="button"], .reply-markup-button');
                  const matches = [...elements].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 3)) return false;
                    const text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                    return /return to main menu|main menu|^menu$/i.test(text);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                let lastKbToggleAt = 0;
                function ensureReplyKeyboardVisibleIfCollapsed() {
                  const now = Date.now();
                  if (now - lastKbToggleAt < 4000) return;
                  const scope = document.querySelector('.chat.active') || document;
                  const rk = scope.querySelector('.reply-keyboard, .ReplyKeyboard');
                  const rkVisible = rk && rk.isConnected && rk.getClientRects().length > 0 && rk.getBoundingClientRect().height > 12;
                  if (rkVisible) return;

                  const toggleSelectors = [
                    '.chat.active .chat-input button.toggle-reply-markup',
                    '.chat.active .chat-input button[class*="botkeyboard"]',
                    '.chat.active .chat-input .tgico-botkeyboard',
                    '.chat-input button.toggle-reply-markup',
                    '.chat-input button[class*="botkeyboard"]'
                  ];
                  for (const sel of toggleSelectors) {
                    const btn = document.querySelector(sel);
                    if (btn && btn.isConnected && btn.getClientRects().length > 0) {
                      lastKbToggleAt = now;
                      dispatchFullTap(btn.closest('button') || btn);
                      return;
                    }
                  }
                }

                function findTaskOrHandleCancel() {
                  const taskBtn = findTasksButton();
                  if (taskBtn) return taskBtn;

                  const returnMenuBtn = findReturnToMainMenuButton();
                  if (returnMenuBtn) {
                    if (!returnMenuBtn._clicked) {
                      returnMenuBtn._clicked = true;
                      logTg('Clicking Return to main menu...', 'WARN');
                      dispatchFullTap(returnMenuBtn);
                      setTimeout(() => { delete returnMenuBtn._clicked; }, 3000);
                    }
                    return null;
                  }

                  ensureReplyKeyboardVisibleIfCollapsed();

                  const cancelBtn = findCancelButton();
                  if (cancelBtn) {
                    if (!cancelBtn._clicked) {
                      cancelBtn._clicked = true;
                      logTg('Tasks not found, clicking Cancel...', 'WARN');
                      dispatchFullTap(cancelBtn);
                      setTimeout(() => { delete cancelBtn._clicked; }, 3000);
                    }
                    return null;
                  }
                  return null;
                }

                function findCookiesButtonPayGo() {
                  const elements = document.querySelectorAll('button, div[role="button"], .reply-markup-button');
                  const matches = [...elements].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 2)) return false;
                    const text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                    return /cookies/i.test(text);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function findCreateInstButtonPayGo() {
                  const elements = document.querySelectorAll('button, div[role="button"], .reply-markup-button');
                  const matches = [...elements].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 2)) return false;
                    const text = (el.innerText || el.textContent || '').trim();
                    return /Create Inst \(2FA\)/i.test(text);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function findDynamicAmountButton() {
                  const elements = document.querySelectorAll('button, div[role="button"], .reply-markup-button');
                  const matches = [...elements].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 3)) return false;
                    const text = (el.innerText || el.textContent || '').trim();
                    if (/2fa|create\s*inst/i.test(text)) return false;
                    return /\(\s*\$\s*0\.0\d+\s*\)/i.test(text);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function findDynamicCreateInstButtonTaskL1() {
                  const elements = document.querySelectorAll('button, div[role="button"], .reply-markup-button');
                  const matches = [...elements].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 3)) return false;
                    const text = (el.innerText || el.textContent || '').trim();
                    if (/2fa/i.test(text)) return false;
                    return (/Create Inst/i.test(text) && /\$\s*0\.0\d+/i.test(text)) || /^Create Inst/i.test(text);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function findFinalStartButton() {
                  const inlineElements = document.querySelectorAll(
                    '.bubble:not(.is-out) .reply-markup .reply-markup-button, .reply-markup .reply-markup-button, .reply-markup button, .reply-markup div[role="button"], .InlineButtons button'
                  );
                  const fallbackElements = document.querySelectorAll(
                    '.reply-keyboard .reply-markup-button, .reply-markup-button, .reply-keyboard button, .reply-keyboard div[role="button"], .ReplyKeyboard button'
                  );

                  const filterStartButtons = list => [...new Set(list)].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 5)) return false;
                    const rawText = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                    const emojiText = getButtonTextWithEmoji(el);
                    const text = rawText || emojiText;
                    if (!text || text.startsWith('/') || /\/start/i.test(text) || /\/start/i.test(emojiText)) return false;
                    return text === 'Start' || /^Start$/i.test(text) || /^(?!\/)(?:[^\s\/]{1,6}\s*)?Start$/i.test(text) || /^(?!\/)(?:[^\s\/]{1,6}\s*)?Start$/i.test(emojiText);
                  });

                  let matches = filterStartButtons(inlineElements);
                  if (matches.length === 0) {
                    matches = filterStartButtons(fallbackElements);
                  }
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function findGetCodeButton() {
                  const elements = document.querySelectorAll('button, div[role="button"], .reply-markup-button');
                  const matches = [...elements].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 5)) return false;
                    const text = ((el.innerText || el.textContent || '') + ' ' + getButtonTextWithEmoji(el)).replace(/\s+/g, ' ').trim();
                    return /Get\s*code/i.test(text);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function getAllEmailsOnScreen() {
                  const reEmail = /Email:\s*([a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,})/gi;
                  const bodyText = getChatAreaText() + '\n' + (document.body.innerText || '');
                  return [...bodyText.matchAll(reEmail)].map(m => m[1].trim());
                }

                function getAllLoginsOnScreen() {
                  const reLogin = /Login:\s*([^\s\n]+)/gi;
                  const bodyText = getChatAreaText() + '\n' + (document.body.innerText || '');
                  return [...bodyText.matchAll(reLogin)].map(m => m[1].trim());
                }

                function parseRateLimitWaitSeconds(text) {
                  if (!text) return 0;
                  const s = String(text);
                  const m = s.match(/(?:making\s+requests\s+too\s+often|too\s+often|rate\s*limit|please\s+wait)[^0-9]{0,40}(\d+)\s*(?:sec|secs|second|seconds|s\b)/i)
                    || s.match(/wait\s*(\d+)\s*(?:sec|secs|second|seconds|s\b)/i);
                  if (!m || !m[1]) return 0;
                  const sec = parseInt(m[1], 10);
                  return (!isNaN(sec) && sec > 0 && sec <= 120) ? sec : 0;
                }

                function getLastIncomingSnapKeyAndText() {
                  const incoming = getActiveIncomingBubbles();
                  if (incoming.length === 0) return { count: 0, lastKey: '', lastText: '' };
                  const last = incoming[incoming.length - 1];
                  const lastMid = last.getAttribute('data-mid') || last.dataset?.mid || last.querySelector('[data-mid]')?.getAttribute('data-mid') || '';
                  const lastText = (last.innerText || last.textContent || '').replace(/\s+/g, ' ').trim();
                  return { count: incoming.length, lastKey: lastMid, lastText: lastText };
                }

                function detectFreshRateLimitWaitSec(prevSnap) {
                  const incoming = getActiveIncomingBubbles();
                  if (incoming.length === 0) return 0;
                  let newBubbles = [];
                  if (prevSnap && prevSnap.lastKey) {
                    const idx = incoming.findIndex(b => {
                      const m = b.getAttribute('data-mid') || b.dataset?.mid || b.querySelector('[data-mid]')?.getAttribute('data-mid') || '';
                      return m && m === prevSnap.lastKey;
                    });
                    if (idx !== -1) {
                      newBubbles = incoming.slice(idx + 1);
                    }
                  }
                  if (newBubbles.length === 0 && incoming.length > (prevSnap ? prevSnap.count : 0)) {
                    newBubbles = incoming.slice(prevSnap ? prevSnap.count : 0);
                  }
                  if (newBubbles.length === 0 && incoming.length > 0 && prevSnap) {
                    const last = incoming[incoming.length - 1];
                    const lastTxt = (last.innerText || last.textContent || '').replace(/\s+/g, ' ').trim();
                    if (lastTxt && lastTxt !== prevSnap.lastText) {
                      newBubbles = [last];
                    }
                  }
                  for (let i = newBubbles.length - 1; i >= 0; i--) {
                    const txt = (newBubbles[i].innerText || newBubbles[i].textContent || '').replace(/\s+/g, ' ').trim();
                    if (/making\s+requests\s+too\s+often|too\s+often|please\s+wait\s+\d+\s*sec/i.test(txt)) {
                      const sec = parseRateLimitWaitSeconds(txt);
                      if (sec > 0) return sec;
                    }
                  }
                  return 0;
                }

                function hasAnyCancelReturnOrTaskButton() {
                  return !!findTasksButton() || !!findReturnToMainMenuButton() || !!findCancelButton();
                }

                async function executeStepWithVerify(stepName, findBtnFn, isConfirmedFn, fastPoll, myToken) {
                  logTg('Searching: ' + stepName);
                  const pollDelay = fastPoll ? 80 : 400;
                  const maxSearch = fastPoll ? 150 : 180;
                  const isFinalStartStep = /Final Start button/i.test(stepName);
                  const isCancelReturnTaskStep = /Tasks \/ Cancel|Cancel previous task/i.test(stepName);

                  let btn = null;
                  let slashStartSent = false;
                  let noBtnSince = Date.now();
                  let lastCancelReturnActionAt = 0;

                  if (isCancelReturnTaskStep) {
                    ensureReplyKeyboardVisibleIfCollapsed();
                  }

                  for (let i = 0; i < maxSearch; i++) {
                    if (!isAutoActive(myToken)) return false;
                    if (isCancelReturnTaskStep && isConfirmedFn()) return true;
                    const activeChatTxt = getActiveChatContainer()?.innerText || '';
                    if (isCancelReturnTaskStep && activeChatTxt.includes('Updating')) {
                      noBtnSince = Date.now();
                      await sleep(pollDelay);
                      continue;
                    }
                    if (isCancelReturnTaskStep && hasAnyCancelReturnOrTaskButton()) {
                      noBtnSince = Date.now();
                      if (!findTasksButton()) {
                        lastCancelReturnActionAt = Date.now();
                      }
                    }
                    btn = findBtnFn();
                    if (btn) break;

                    if (isCancelReturnTaskStep && !slashStartSent) {
                      ensureReplyKeyboardVisibleIfCollapsed();
                      if (!hasAnyCancelReturnOrTaskButton()) {
                        const now = Date.now();
                        const noBtnElapsed = now - noBtnSince;
                        const sinceCancelReturn = lastCancelReturnActionAt > 0 ? (now - lastCancelReturnActionAt) : 99999;
                        if (noBtnElapsed >= 2000 && sinceCancelReturn >= 4000) {
                          slashStartSent = true;
                          logTg(stepName + ': no Cancel/Return/Task button after 2s -> sending /start...', 'WARN');
                          await sendTextRobustF2('/start', myToken);
                          await waitForMessageDelivery(4000, myToken);
                          noBtnSince = Date.now();
                          continue;
                        }
                      }
                    }
                    await sleep(pollDelay);
                  }

                  if (!btn) {
                    if (isConfirmedFn()) return true;
                    logTg(stepName + ' not found.', 'ERROR');
                    return false;
                  }

                  if (isFinalStartStep) await sleep(400);
                  let startButtonClicked = false;

                  for (let attempt = 1; attempt <= 30; attempt++) {
                    if (!isAutoActive(myToken)) return false;
                    btn = findBtnFn();

                    if (!btn) {
                      if (isConfirmedFn()) {
                        logTg(stepName + ' confirmed!', 'SUCCESS');
                        return true;
                      }
                      await sleep(900);
                      continue;
                    }

                    const beforeSnap = getChatSnapshotCount();
                    const incomingSnapBeforeClick = isFinalStartStep ? getLastIncomingSnapKeyAndText() : null;
                    const clickTarget = btn.closest('button, .reply-markup-button') || btn;
                    if (isFinalStartStep) startButtonClicked = true;
                    clickTarget.click();

                    await waitForMessageDelivery(5000, myToken);
                    if (!isAutoActive(myToken)) return false;

                    const waitChecks = 20;
                    for (let w = 0; w < waitChecks; w++) {
                      await sleep(250);
                      if (!isAutoActive(myToken)) return false;
                      if (isConfirmedFn()) {
                        logTg(stepName + ' confirmed!', 'SUCCESS');
                        return true;
                      }
                      if (isFinalStartStep && incomingSnapBeforeClick) {
                        const rateWaitSec = detectFreshRateLimitWaitSec(incomingSnapBeforeClick);
                        if (rateWaitSec > 0) {
                          logTg(stepName + ': rate limit (' + rateWaitSec + 's) -> waiting ' + rateWaitSec + 's to re-click Start button...', 'WARN');
                          const waitUntil = Date.now() + (rateWaitSec * 1000) + 350;
                          while (Date.now() < waitUntil) {
                            if (!isAutoActive(myToken)) return false;
                            if (isConfirmedFn()) {
                              logTg(stepName + ' confirmed!', 'SUCCESS');
                              return true;
                            }
                            await sleep(250);
                          }
                          break;
                        }
                      }
                    }

                    const afterSnap = getChatSnapshotCount();
                    if (afterSnap !== beforeSnap && isConfirmedFn()) {
                      return true;
                    }
                  }
                  return false;
                }

                function getActiveChatTitleText() {
                  const activeChat = getActiveChatContainer();
                  const activeSelectors = [
                    '.topbar .peer-title',
                    '.chat-info .peer-title',
                    '.peer-title'
                  ];
                  if (activeChat) {
                    for (const sel of activeSelectors) {
                      const el = activeChat.querySelector(sel);
                      if (el && el.isConnected) {
                        const txt = getButtonTextWithEmoji(el);
                        if (txt) return txt.toLowerCase();
                      }
                    }
                  }
                  const fallbackSelectors = [
                    '.chat.active .topbar .peer-title',
                    '.chat.active .chat-info .peer-title',
                    '#column-center .topbar .chat-info .peer-title',
                    '#column-center .topbar .peer-title',
                    '.topbar .chat-info .peer-title'
                  ];
                  for (const sel of fallbackSelectors) {
                    const els = document.querySelectorAll(sel);
                    for (let i = els.length - 1; i >= 0; i--) {
                      const el = els[i];
                      if (!el.isConnected || !el.getClientRects().length) continue;
                      if (el.closest('.sidebar-left')) continue;
                      const rect = el.getBoundingClientRect();
                      if (rect.width > 0 && rect.height > 0 && rect.right > 0 && rect.left < (window.innerWidth || 500)) {
                        const txt = getButtonTextWithEmoji(el);
                        if (txt) return txt.toLowerCase();
                      }
                    }
                  }
                  return '';
                }

                function isActiveChatMatching(matchTerms) {
                  const activeTitle = getActiveChatTitleText();
                  if (activeTitle && matchTerms.some(t => activeTitle.includes(t.toLowerCase()))) {
                    return true;
                  }
                  const hashLow = (window.location.hash || '').toLowerCase();
                  if (hashLow && matchTerms.some(t => t.includes('_') && hashLow.includes(t.toLowerCase()))) {
                    return true;
                  }
                  return false;
                }

                function findVisibleMobileBackButton() {
                  const selectors = [
                    '.chat.active .sidebar-back-button',
                    '.chat.active .topbar button.btn-icon.tgico-left',
                    '.chat.active .topbar .btn-icon.tgico-left',
                    '.topbar .sidebar-back-button',
                    '.topbar button.btn-icon[class*="left"]',
                    '.topbar button[aria-label*="Back" i]'
                  ];
                  for (const sel of selectors) {
                    const els = document.querySelectorAll(sel);
                    for (const el of els) {
                      if (!el.isConnected || !el.getClientRects().length) continue;
                      const rect = el.getBoundingClientRect();
                      const st = getComputedStyle(el);
                      if (rect.width > 10 && rect.height > 10 && rect.left >= -5 && rect.right <= window.innerWidth && st.display !== 'none' && st.visibility !== 'hidden') {
                        return el;
                      }
                    }
                  }
                  return null;
                }

                function dispatchFullTap(el) {
                  if (!el) return;
                  try {
                    const rect = el.getBoundingClientRect();
                    const cx = Math.round(rect.left + rect.width / 2);
                    const cy = Math.round(rect.top + rect.height / 2);
                    const opts = { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy };
                    try { el.dispatchEvent(new PointerEvent('pointerdown', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, opts))); } catch (_) {}
                    try { el.dispatchEvent(new MouseEvent('mousedown', opts)); } catch (_) {}
                    try { el.dispatchEvent(new PointerEvent('pointerup', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, opts))); } catch (_) {}
                    try { el.dispatchEvent(new MouseEvent('mouseup', opts)); } catch (_) {}
                    el.click();
                  } catch (_) {
                    try { el.click(); } catch (__) {}
                  }
                }

                // Telegram Web K reply-markup buttons react most reliably to direct .click()
                function tapTelegramButton(el, useFullTapFallback = false) {
                  if (!el || !el.isConnected) return false;
                  const target = el.closest('button, .reply-markup-button') || el;
                  try {
                    target.scrollIntoView({ block: 'center', behavior: 'instant' });
                  } catch (_) {}
                  if (useFullTapFallback) {
                    dispatchFullTap(target);
                  } else {
                    try {
                      target.click();
                    } catch (_) {
                      dispatchFullTap(target);
                    }
                  }
                  return true;
                }

                async function switchToBotChat(botHandle, matchTerms, myToken, searchQuery) {
                  if (isActiveChatMatching(matchTerms)) {
                    return true;
                  }

                  logTg('Switching chat to ' + (botHandle ? ('@' + botHandle) : (searchQuery || '')), 'INFO');

                  // 1. Try direct Telegram Web K hash navigation first if we know the exact @handle
                  if (botHandle) {
                    try {
                      const targetHash = '#@' + botHandle;
                      if (window.location.hash !== targetHash) {
                        window.location.hash = targetHash;
                      }
                      for (let w = 0; w < 14; w++) {
                        if (!isAnyAutoActive(myToken)) return false;
                        await sleep(250);
                        if (isActiveChatMatching(matchTerms)) {
                          logTg('Opened @' + botHandle + ' via hash!', 'SUCCESS');
                          return true;
                        }
                      }
                    } catch (_) {}
                  }

                  // 2. On mobile view, open chat list first if back button is visible
                  const chatListEl = document.querySelector('#chatlist-container, .chatlist-top, .sidebar-left .chatlist');
                  const chatListVisible = chatListEl && chatListEl.getBoundingClientRect().right > 40 && chatListEl.getBoundingClientRect().left >= -10;
                  if (!chatListVisible) {
                    const backBtn = findVisibleMobileBackButton();
                    if (backBtn) {
                      dispatchFullTap(backBtn);
                      await sleep(750);
                    }
                  }

                  for (let attempt = 0; attempt < 5; attempt++) {
                    if (!isAnyAutoActive(myToken)) return false;
                    const chatRows = document.querySelectorAll('#chatlist-container a.row, .chatlist-chat, a.row[data-peer-id], .sidebar-left a.row');
                    for (const chat of chatRows) {
                      const titleEl = chat.querySelector('.peer-title, .title, [class*="title"]');
                      const titleText = (titleEl ? getButtonTextWithEmoji(titleEl) : '').toLowerCase();
                      const hrefText = (chat.getAttribute('href') || '').toLowerCase();
                      if ((titleText && matchTerms.some(t => titleText.includes(t.toLowerCase()))) ||
                          (botHandle && hrefText.includes(botHandle.toLowerCase()))) {
                        chat.scrollIntoView({ block: 'center' });
                        await sleep(150);
                        dispatchFullTap(chat);
                        for (let w = 0; w < 12; w++) {
                          await sleep(250);
                          if (isActiveChatMatching(matchTerms)) {
                            logTg('Switched to ' + (titleText || botHandle) + '!', 'SUCCESS');
                            return true;
                          }
                        }
                      }
                    }
                    await sleep(350);
                  }

                  // 3. Search bar fallback in sidebar (try @botHandle first, then title query)
                  const queries = [];
                  if (botHandle) queries.push('@' + botHandle);
                  if (searchQuery && searchQuery.trim()) queries.push(searchQuery.trim());
                  for (const q of queries) {
                    const searchInput = document.querySelector('.sidebar-header input.input-search, .input-search input, input.input-search, #chatlist-container input[type="search"], .sidebar-left input');
                    if (searchInput && searchInput.isConnected) {
                      try {
                        dispatchFullTap(searchInput);
                        searchInput.focus();
                        searchInput.value = q;
                        searchInput.dispatchEvent(new Event('input', { bubbles: true }));
                        await sleep(1100);
                        const searchRows = document.querySelectorAll('#search-container a.row, .search-group a.row, .chatlist-chat, a.row[data-peer-id], .sidebar-left a.row');
                        for (const chat of searchRows) {
                          const titleEl = chat.querySelector('.peer-title, .title, [class*="title"]');
                          const titleText = (titleEl ? getButtonTextWithEmoji(titleEl) : (chat.innerText || '')).toLowerCase();
                          const rowFull = (chat.innerText || chat.textContent || '').toLowerCase();
                          if ((titleText && matchTerms.some(t => titleText.includes(t.toLowerCase()))) ||
                              (botHandle && rowFull.includes(botHandle.toLowerCase()))) {
                            chat.scrollIntoView({ block: 'center' });
                            await sleep(150);
                            dispatchFullTap(chat);
                            for (let w = 0; w < 12; w++) {
                              await sleep(250);
                              if (isActiveChatMatching(matchTerms)) {
                                logTg('Switched via search to ' + (titleText || botHandle) + '!', 'SUCCESS');
                                return true;
                              }
                            }
                          }
                        }
                      } catch (_) {}
                    }
                  }

                  if (botHandle) {
                    const targetUrl = 'https://web.telegram.org/k/#@' + botHandle;
                    logTg('Reloading into @' + botHandle + '...', 'WARN');
                    window.location.href = targetUrl;
                    await sleep(1500);
                    if (isActiveChatMatching(matchTerms)) {
                      return true;
                    }
                    window.location.reload();
                  }
                  return false;
                }

                async function waitForBotChatReady(matchTerms, myToken) {
                  for (let i = 0; i < 30; i++) {
                    if (!isAnyAutoActive(myToken)) return false;
                    const txt = document.body?.innerText || '';
                    if (!txt.includes('Updating') && (!matchTerms || isActiveChatMatching(matchTerms))) break;
                    await sleep(500);
                  }
                  await sleep(900);
                  return isAnyAutoActive(myToken) && (!matchTerms || isActiveChatMatching(matchTerms));
                }

                async function runTaskL1Flow(myToken) {
                  const takslyTerms = ['taksly', 'taskl1'];
                  logTg('Starting Taksly Bot flow...', 'INFO');
                  const switched = await switchToBotChat('Taskl1_bot', takslyTerms, myToken);
                  if (!switched || !(await waitForBotChatReady(takslyTerms, myToken))) return;

                  const step1Ok = await executeStepWithVerify(
                    'Tasks / Cancel (Taksly)',
                    () => isActiveChatMatching(takslyTerms) ? findTaskOrHandleCancel() : null,
                    () => isActiveChatMatching(takslyTerms) && !!findDynamicAmountButton(),
                    false,
                    myToken
                  );
                  if (!step1Ok || !isAutoActive(myToken)) return;

                  const step2Ok = await executeStepWithVerify(
                    'Amount button ($0.0...)',
                    () => isActiveChatMatching(takslyTerms) ? findDynamicAmountButton() : null,
                    () => isActiveChatMatching(takslyTerms) && !!findDynamicCreateInstButtonTaskL1(),
                    false,
                    myToken
                  );
                  if (!step2Ok || !isAutoActive(myToken)) return;

                  const step3Ok = await executeStepWithVerify(
                    'Create Inst (Taksly)',
                    () => isActiveChatMatching(takslyTerms) ? findDynamicCreateInstButtonTaskL1() : null,
                    () => isActiveChatMatching(takslyTerms) && !!findFinalStartButton(),
                    false,
                    myToken
                  );
                  if (!step3Ok || !isAutoActive(myToken)) return;

                  const allLoginsBefore = getAllLoginsOnScreen();
                  const lastLoginBefore = allLoginsBefore.length > 0 ? allLoginsBefore[allLoginsBefore.length - 1] : '';

                  const step4Ok = await executeStepWithVerify(
                    'Final Start button (Taksly)',
                    () => isActiveChatMatching(takslyTerms) ? findFinalStartButton() : null,
                    () => {
                      if (!isActiveChatMatching(takslyTerms)) return false;
                      const cur = getAllLoginsOnScreen();
                      const latest = cur.length > 0 ? cur[cur.length - 1] : '';
                      return latest && latest !== lastLoginBefore;
                    },
                    true,
                    myToken
                  );
                  if (!step4Ok || !isAutoActive(myToken)) return;

                  logTg('Waiting for new Login username...', 'INFO');
                  for (let i = 0; i < 60; i++) {
                    if (!isAutoActive(myToken)) return;
                    const curLogins = getAllLoginsOnScreen();
                    const latestLogin = curLogins.length > 0 ? curLogins[curLogins.length - 1] : '';
                    if (latestLogin && latestLogin !== lastLoginBefore) {
                      logTg('Captured username: ' + latestLogin, 'SUCCESS');
                      if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onUsernameCaptured === 'function') {
                        window.AndroidTgBridge.onUsernameCaptured(latestLogin);
                      }
                      await runPayGoeasyFlow(myToken);
                      return;
                    }
                    await sleep(500);
                  }
                }

                async function runPayGoeasyFlow(myToken, forceCancelFirst = false) {
                  const paygoTerms = ['paygobot', 'paygoeasy', 'paygo'];
                  logTg(forceCancelFirst ? 'Mail restricted -> PayGoBot Cancel & Tasks...' : 'Starting PayGoBot email flow...', 'INFO');
                  const switched = await switchToBotChat('PayGoeasy_bot', paygoTerms, myToken);
                  if (!switched || !(await waitForBotChatReady(paygoTerms, myToken))) return;

                  const initialEmails = getAllEmailsOnScreen();
                  const initialLastEmail = initialEmails.length > 0 ? initialEmails[initialEmails.length - 1] : '';

                  if (forceCancelFirst) {
                    ensureReplyKeyboardVisibleIfCollapsed();
                    await sleep(250);
                    const needCancel = isActiveChatMatching(paygoTerms) &&
                      !findTasksButton() &&
                      !findCookiesButtonPayGo() &&
                      !findCreateInstButtonPayGo() &&
                      !!findCancelButton();
                    if (needCancel) {
                      const snapBeforeCancel = getChatSnapshotCount();
                      const cancelOk = await executeStepWithVerify(
                        'Cancel previous task (PayGoBot)',
                        () => isActiveChatMatching(paygoTerms) ? findCancelButton() : null,
                        () => {
                          if (!isActiveChatMatching(paygoTerms)) return false;
                          if (findTasksButton() || findReturnToMainMenuButton()) {
                            return true;
                          }
                          return getChatSnapshotCount() !== snapBeforeCancel && !findCancelButton();
                        },
                        false,
                        myToken
                      );
                      if (!cancelOk || !isAutoActive(myToken)) return;
                    }
                  }

                  const hasCookiesOrCreate = () =>
                    isActiveChatMatching(paygoTerms) &&
                    (!!findCookiesButtonPayGo() || !!findCreateInstButtonPayGo() || (!forceCancelFirst && !!findFinalStartButton()));

                  if (!hasCookiesOrCreate()) {
                    const step1Ok = await executeStepWithVerify(
                      'Tasks / Cancel (PayGoBot)',
                      () => isActiveChatMatching(paygoTerms) ? findTaskOrHandleCancel() : null,
                      () => isActiveChatMatching(paygoTerms) && (!!findCookiesButtonPayGo() || !!findCreateInstButtonPayGo() || !!findFinalStartButton()),
                      false,
                      myToken
                    );
                    if (!step1Ok || !isAutoActive(myToken)) return;
                  }

                  if (findCookiesButtonPayGo() && !findCreateInstButtonPayGo() && !findFinalStartButton()) {
                    const cookiesStepOk = await executeStepWithVerify(
                      'Cookies (PayGoBot)',
                      () => isActiveChatMatching(paygoTerms) ? findCookiesButtonPayGo() : null,
                      () => isActiveChatMatching(paygoTerms) && (!!findCreateInstButtonPayGo() || !!findFinalStartButton()),
                      false,
                      myToken
                    );
                    if (!cookiesStepOk || !isAutoActive(myToken)) return;
                  }

                  if (findCreateInstButtonPayGo() && !findFinalStartButton()) {
                    const step2Ok = await executeStepWithVerify(
                      'Create Inst (2FA)',
                      () => isActiveChatMatching(paygoTerms) ? findCreateInstButtonPayGo() : null,
                      () => isActiveChatMatching(paygoTerms) && !!findFinalStartButton(),
                      false,
                      myToken
                    );
                    if (!step2Ok || !isAutoActive(myToken)) return;
                  }

                  const allEmailsBefore = getAllEmailsOnScreen();
                  const lastEmailBefore = (allEmailsBefore.length > 0 ? allEmailsBefore[allEmailsBefore.length - 1] : '') || initialLastEmail;

                  const step3Ok = await executeStepWithVerify(
                    'Final Start button (PayGoBot)',
                    () => isActiveChatMatching(paygoTerms) ? findFinalStartButton() : null,
                    () => {
                      if (!isActiveChatMatching(paygoTerms)) return false;
                      const cur = getAllEmailsOnScreen();
                      const latest = cur.length > 0 ? cur[cur.length - 1] : '';
                      return latest && latest !== lastEmailBefore;
                    },
                    true,
                    myToken
                  );
                  if (!step3Ok || !isAutoActive(myToken)) return;

                  logTg('Waiting for new Email...', 'INFO');
                  for (let i = 0; i < 45; i++) {
                    if (!isAutoActive(myToken)) return;
                    const curEmails = getAllEmailsOnScreen();
                    const latestEmail = curEmails.length > 0 ? curEmails[curEmails.length - 1] : '';
                    if (latestEmail && latestEmail !== lastEmailBefore) {
                      const st = readBridgeState();
                      const existingBlocked = Array.isArray(st.igBlockedOtps) ? st.igBlockedOtps : [];
                      const blockedSet = new Set([
                        ...existingBlocked,
                        ...extractSixDigitCodesFromText(getChatAreaText())
                      ]);
                      logTg('Captured Email: ' + latestEmail + ' -> Applying in Main Browser!', 'SUCCESS');
                      if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onEmailCaptured === 'function') {
                        window.AndroidTgBridge.onEmailCaptured(latestEmail, JSON.stringify([...blockedSet]));
                      }
                      return;
                    }
                    await sleep(350);
                  }
                }

                async function runPayGoOtpFlow(myToken) {
                  const paygoTerms = ['paygobot', 'paygoeasy', 'paygo'];
                  logTg('OTP requested -> switching to PayGoBot...', 'INFO');
                  const switched = await switchToBotChat('PayGoeasy_bot', paygoTerms, myToken);
                  if (!switched || !(await waitForBotChatReady(paygoTerms, myToken))) return;

                  const st = readBridgeState();
                  const savedBlocked = Array.isArray(st.igBlockedOtps) ? st.igBlockedOtps : [];
                  const blockedOldCodes = new Set(
                    [st.igOtp, st.igLastFilledOtp, ...savedBlocked].filter(c => /^[0-9]{6}$/.test(String(c)))
                  );

                  const chatTextBefore = getChatAreaText();
                  const allOtpsBefore = extractSixDigitCodesFromText(chatTextBefore);
                  allOtpsBefore.forEach(c => blockedOldCodes.add(c));

                  if (window.AndroidTgBridge && typeof window.AndroidTgBridge.updateBlockedOtps === 'function') {
                    window.AndroidTgBridge.updateBlockedOtps(JSON.stringify([...blockedOldCodes]));
                  }

                  const snapshotBeforeClick = getChatSnapshotCount();
                  const codeCountBeforeClick = allOtpsBefore.length;

                  let codeBtn = null;
                  for (let i = 0; i < 30; i++) {
                    if (!isAutoActive(myToken)) return;
                    ensureReplyKeyboardVisibleIfCollapsed();
                    codeBtn = findGetCodeButton();
                    if (codeBtn && codeBtn.getClientRects().length > 0) {
                      break;
                    }
                    await sleep(800);
                  }

                  let getCodeClickedAt = Date.now();
                  if (codeBtn) {
                    const latestBeforeClick = extractSixDigitCodesFromText(getChatAreaText());
                    latestBeforeClick.forEach(c => blockedOldCodes.add(c));
                    if (window.AndroidTgBridge && typeof window.AndroidTgBridge.updateBlockedOtps === 'function') {
                      window.AndroidTgBridge.updateBlockedOtps(JSON.stringify([...blockedOldCodes]));
                    }
                    codeBtn.scrollIntoView({ block: 'center' });
                    await sleep(250);
                    getCodeClickedAt = Date.now();
                    logTg('Clicking Get code button once...', 'SUCCESS');
                    tapTelegramButton(codeBtn, false);
                    if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onGetCodeClicked === 'function') {
                      window.AndroidTgBridge.onGetCodeClicked();
                    }
                    await waitForMessageDelivery(6000, myToken);
                  } else {
                    logTg('Get code button not found; listening for new OTP...', 'WARN');
                    const curBridge = readBridgeState();
                    const activeTxtLower = (getActiveChatContainer()?.innerText || '').toLowerCase();
                    if (Number(curBridge.igGetCodeClickedAtMs || 0) <= 0 &&
                        (activeTxtLower.includes('searching for email') || activeTxtLower.includes('get code'))) {
                      if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onGetCodeClicked === 'function') {
                        window.AndroidTgBridge.onGetCodeClicked();
                      }
                    }
                  }

                  for (let attempt = 0; attempt < 120; attempt++) {
                    if (!isAutoActive(myToken)) return;
                    if (Date.now() - getCodeClickedAt < 1500) {
                      await sleep(400);
                      continue;
                    }
                    if ((document.body.innerText || '').includes('Updating')) {
                      await sleep(900);
                      continue;
                    }

                    const currentChatText = getChatAreaText();
                    const currentCodes = extractSixDigitCodesFromText(currentChatText);
                    const currentSnapshot = getChatSnapshotCount();
                    const chatChangedAfterClick = currentSnapshot !== snapshotBeforeClick || currentCodes.length > codeCountBeforeClick;

                    const freshCandidates = currentCodes.filter(c => !blockedOldCodes.has(c));
                    const newestFreshOtp = freshCandidates.length > 0 ? freshCandidates[freshCandidates.length - 1] : null;

                    if (newestFreshOtp && chatChangedAfterClick) {
                      blockedOldCodes.add(newestFreshOtp);
                      logTg('Fresh OTP captured: ' + newestFreshOtp + ' -> Returning to Main Browser!', 'SUCCESS');
                      if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onOtpCaptured === 'function') {
                        window.AndroidTgBridge.onOtpCaptured(newestFreshOtp, JSON.stringify([...blockedOldCodes]));
                      }
                      return;
                    }
                    await sleep(2000);
                  }
                  logTg('Timeout waiting for fresh OTP.', 'ERROR');
                }

                function findMessageInputF2() {
                  const activeContainers = [
                    '.chat.active .chat-input div.input-message-input[contenteditable="true"]',
                    '.chat-input div.input-message-input[contenteditable="true"]',
                    'div.input-message-input[contenteditable="true"]'
                  ];
                  for (const sel of activeContainers) {
                    const elements = document.querySelectorAll(sel);
                    for (const el of elements) {
                      if (!el.isConnected || !el.getClientRects().length) continue;
                      const r = el.getBoundingClientRect();
                      const st = getComputedStyle(el);
                      if (r.width > 20 && r.height > 10 && r.right > 0 && r.left < window.innerWidth && st.display !== 'none' && st.visibility !== 'hidden') {
                        return el;
                      }
                    }
                  }
                  return null;
                }

                function findSendButtonF2() {
                  const selectors = [
                    '.chat.active .chat-input button.btn-send',
                    '.chat.active .btn-send-container button.btn-send',
                    '.chat.active .chat-input button.btn-circle.send',
                    '.chat.active .btn-send',
                    '.chat-input button.btn-send',
                    '.chat-input button.btn-circle.send',
                    '.btn-send-container button.btn-send',
                    'button.btn-send',
                    'button.btn-circle.send',
                    '.btn-send',
                    'button.send',
                    '.chat-input button[aria-label*="Send" i]'
                  ];
                  for (const selector of selectors) {
                    const elements = document.querySelectorAll(selector);
                    for (const el of elements) {
                      if (!el.isConnected || !el.getClientRects().length || el.disabled) continue;
                      const cls = (el.className || '').toString().toLowerCase();
                      if (cls.includes('record') || cls.includes('microphone') || cls.includes('btn-scheduled')) continue;
                      const st = getComputedStyle(el);
                      if (st.display === 'none' || st.visibility === 'hidden' || st.pointerEvents === 'none' || parseFloat(st.opacity) < 0.2) {
                        continue;
                      }
                      const r = el.getBoundingClientRect();
                      if (r.width >= 18 && r.height >= 18 && r.right > 0 && r.left < window.innerWidth + 10) {
                        return el;
                      }
                    }
                  }
                  return null;
                }

                async function sendTextRobustF2(textToSend, myToken) {
                  let input = null;
                  for (let i = 0; i < 100; i++) {
                    if (!isAnyAutoActive(myToken)) return false;
                    input = findMessageInputF2();
                    if (input) break;
                    await sleep(60);
                  }
                  if (!input) return false;

                  dispatchFullTap(input);
                  input.focus();
                  await sleep(80);

                  try {
                    const selection = window.getSelection();
                    const range = document.createRange();
                    range.selectNodeContents(input);
                    selection.removeAllRanges();
                    selection.addRange(range);
                    document.execCommand('insertText', false, textToSend);
                  } catch (_) {}

                  const currentAfterExec = (input.innerText || input.textContent || '').trim();
                  if (!currentAfterExec) {
                    input.textContent = textToSend;
                  }

                  try {
                    input.dispatchEvent(new InputEvent('input', {
                      bubbles: true,
                      cancelable: true,
                      composed: true,
                      inputType: 'insertText',
                      data: textToSend
                    }));
                  } catch (_) {
                    input.dispatchEvent(new Event('input', { bubbles: true, composed: true }));
                  }
                  input.dispatchEvent(new Event('change', { bubbles: true, composed: true }));
                  input.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true, cancelable: true, key: 'a' }));

                  const insertedText = (input.innerText || input.textContent || '').trim();
                  if (!insertedText) {
                    return false;
                  }

                  // Wait for mobile microphone icon to morph into the Send paper-plane button
                  for (let attempt = 0; attempt < 8; attempt++) {
                    if (!isAnyAutoActive(myToken)) return false;
                    await sleep(300);

                    const remainingText = (input.innerText || input.textContent || '').trim();
                    if (remainingText.length === 0) {
                      logTg('Message sent (input cleared)!', 'SUCCESS');
                      return true;
                    }

                    const sendBtn = findSendButtonF2();
                    if (sendBtn) {
                      logTg('Clicking mobile Send button (attempt ' + (attempt + 1) + ')...', 'INFO');
                      dispatchFullTap(sendBtn);
                      const innerIcon = sendBtn.querySelector('span, svg, .tgico-send');
                      if (innerIcon) {
                        try { innerIcon.click(); } catch (_) {}
                      }
                      await sleep(350);
                    }

                    const afterTapText = (input.innerText || input.textContent || '').trim();
                    if (afterTapText.length === 0) {
                      logTg('Cookie message sent via Send button!', 'SUCCESS');
                      return true;
                    }

                    ['keydown', 'keypress', 'keyup'].forEach(eventName => {
                      input.dispatchEvent(new KeyboardEvent(eventName, {
                        key: 'Enter',
                        code: 'Enter',
                        keyCode: 13,
                        which: 13,
                        shiftKey: false,
                        bubbles: true,
                        cancelable: true,
                        composed: true
                      }));
                    });
                    await sleep(250);

                    if ((input.innerText || input.textContent || '').trim().length === 0) {
                      logTg('Cookie message sent via Enter!', 'SUCCESS');
                      return true;
                    }
                  }

                  return (input.innerText || input.textContent || '').trim().length === 0;
                }

                function findAccountRegisteredButton() {
                  const elements = document.querySelectorAll('button, div[role="button"], .reply-markup-button');
                  const matches = [...elements].filter(el => {
                    if (!isRealTelegramButtonF2(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, 3)) return false;
                    const text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                    return /Account registered/i.test(text);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function countSuccessMessages(text) {
                  const matches = text.match(/account successfully created|your report has been received|report has been received/gi);
                  return matches ? matches.length : 0;
                }

                function countOutgoingBubblesInActiveChat() {
                  const scope = document.querySelector('.chat.active') || document;
                  return scope.querySelectorAll('.bubble.is-out').length;
                }

                async function runCookieSenderFlow(cookies, myToken) {
                  const takslyTerms = ['taksly', 'taskl1'];
                  logTg('Sending Instagram cookies to Taksly Bot...', 'INFO');
                  const switched = await switchToBotChat('Taskl1_bot', takslyTerms, myToken);
                  if (!switched || !(await waitForBotChatReady(takslyTerms, myToken))) return;

                  let sentCookies = false;
                  for (let attempt = 0; attempt < 200; attempt++) {
                    if (!isAutoActive(myToken)) return;
                    if (!isActiveChatMatching(takslyTerms)) {
                      const ok = await switchToBotChat('Taskl1_bot', takslyTerms, myToken);
                      if (!ok) return;
                    }
                    const incoming = getActiveIncomingBubbles();
                    const recentText = incoming.slice(-3).map(b => b.innerText || b.textContent || '').join('\n').toLowerCase();
                    const chatText = getChatAreaText().toLowerCase();
                    if (recentText.includes('please send the account') || chatText.includes('please send the account')) {
                      await sleep(450);
                      sentCookies = await sendTextRobustF2(cookies, myToken);
                      if (sentCookies) {
                        logTg('Cookies pasted & sent. Waiting for Account registered button...', 'SUCCESS');
                        break;
                      }
                    }
                    await sleep(250);
                  }

                  if (!sentCookies) {
                    logTg('Could not send cookies to Taksly Bot.', 'WARN');
                    return;
                  }

                  for (let attempt = 0; attempt < 250; attempt++) {
                    if (!isAutoActive(myToken)) return;
                    const btn = findAccountRegisteredButton();
                    if (btn) {
                      const incomingBefore = getActiveIncomingBubbles();
                      const initialIncomingCount = incomingBefore.length;
                      const initialLastIncomingText = initialIncomingCount > 0
                        ? (incomingBefore[initialIncomingCount - 1].innerText || '').replace(/\s+/g, ' ').trim()
                        : '';
                      const initialSuccessCount = countSuccessMessages(getChatAreaText());
                      const initialOutCount = countOutgoingBubblesInActiveChat();

                      logTg('Clicking Account registered...', 'SUCCESS');
                      dispatchFullTap(btn);

                      let replyConfirmed = false;
                      let retriedTap = false;

                      for (let w = 0; w < 240; w++) {
                        if (!isAutoActive(myToken)) return;
                        await sleep(500);

                        const currentChatText = getChatAreaText();
                        const currentSuccessCount = countSuccessMessages(currentChatText);
                        const incomingNow = getActiveIncomingBubbles();
                        const lastIncomingNow = incomingNow.length > 0
                          ? (incomingNow[incomingNow.length - 1].innerText || '').replace(/\s+/g, ' ').trim()
                          : '';

                        const hasNewIncomingBubble =
                          incomingNow.length > initialIncomingCount &&
                          lastIncomingNow.length > 0 &&
                          !/press the button to confirm registration/i.test(lastIncomingNow);

                        const hasModifiedReply =
                          lastIncomingNow !== initialLastIncomingText &&
                          /received|created|confirmed|approved|success|please wait|task|menu/i.test(lastIncomingNow);

                        if (currentSuccessCount > initialSuccessCount || hasNewIncomingBubble || hasModifiedReply) {
                          replyConfirmed = true;
                          logTg('Bot reply/confirmation received! Restarting from Tasks (no refresh)...', 'SUCCESS');
                          break;
                        }

                        // Retry tap once if outgoing click didn't send yet after 8s
                        if (!retriedTap && w === 16 && countOutgoingBubblesInActiveChat() === initialOutCount) {
                          const retryBtn = findAccountRegisteredButton();
                          if (retryBtn) {
                            retriedTap = true;
                            logTg('Retrying Account registered tap...', 'WARN');
                            dispatchFullTap(retryBtn);
                          }
                        }
                      }

                      if (!replyConfirmed) {
                        logTg('Timed out waiting for Account registered confirmation reply.', 'WARN');
                        return;
                      }

                      if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onCookiesConfirmed === 'function') {
                        window.AndroidTgBridge.onCookiesConfirmed();
                      }
                      readBridgeState();
                      await sleep(650);
                      setTimeout(() => {
                        if (isAutoActive() && typeof window.__tgCheckAndDispatch === 'function') {
                          window.__tgCheckAndDispatch();
                        }
                      }, 250);
                      return;
                    }
                    await sleep(250);
                  }
                }

                // ==================== xAuto (Master Mine Income X + Taksly Bot) ====================

                function getIncomingBubbleKey(bubble, fallbackIdx) {
                  if (!bubble) return '';
                  const mid = bubble.getAttribute('data-mid') || bubble.dataset?.mid || bubble.querySelector('[data-mid]')?.getAttribute('data-mid') || '';
                  if (mid) return 'mid:' + mid;
                  const txt = (bubble.innerText || bubble.textContent || '').replace(/\s+/g, ' ').trim();
                  return 'idx:' + fallbackIdx + ':' + txt.slice(0, 60);
                }

                function extractCleanTextFromBubbleX(bubble) {
                  if (!bubble) return '';
                  const parts = [];
                  const walk = (node) => {
                    if (!node) return;
                    if (node.nodeType === 3) {
                      const v = node.nodeValue || '';
                      if (v) parts.push(v);
                      return;
                    }
                    if (node.nodeType !== 1) return;
                    if (node.matches && node.matches('.time, .time-inner, .message-time, .reactions, .reply-markup, .InlineButtons, .message-views, [class*="time-"]')) {
                      return;
                    }
                    const tag = node.tagName;
                    const isBlock = tag === 'DIV' || tag === 'P' || tag === 'BR' || tag === 'LI' || tag === 'CODE' || tag === 'PRE';
                    if (isBlock) parts.push(' ');
                    const ch = node.childNodes;
                    for (let i = 0; i < ch.length; i++) walk(ch[i]);
                    if (isBlock) parts.push(' ');
                  };
                  walk(bubble);
                  return parts.join('').replace(/\s+/g, ' ').trim();
                }

                function extractXBubbleOtpCodes(bubble) {
                  if (!bubble) return [];
                  const codes = [];
                  const addCode = (c) => {
                    if (/^[0-9]{6}$/.test(c)) codes.push(c);
                  };
                  try {
                    const codeEls = bubble.querySelectorAll('code, pre, .monospace-text, [class*="monospace"], strong, b');
                    codeEls.forEach(el => {
                      if (el.closest('.time, .time-inner, .message-time, .reply-markup, .InlineButtons')) return;
                      const t = (el.textContent || el.innerText || '').trim();
                      extractSixDigitCodesFromText(t).forEach(addCode);
                    });
                  } catch (_) {}
                  const cleanTxt = extractCleanTextFromBubbleX(bubble);
                  extractSixDigitCodesFromText(cleanTxt).forEach(addCode);
                  const raw = (bubble.textContent || bubble.innerText || '').replace(/[\u200B-\u200F\uFEFF\u00AD]/g, '');
                  const splitTimeRaw = raw.replace(/([0-9]{6})(?=(?:edited\s*)?(?:[01]?\d|2[0-3]):[0-5]\d(?:\s*[AP]M)?)/gi, '$1 ');
                  extractSixDigitCodesFromText(splitTimeRaw).forEach(addCode);
                  return [...new Set(codes)];
                }

                function getAllActiveIncomingOtpCodesX() {
                  const out = [];
                  getActiveIncomingBubbles().forEach(b => {
                    extractXBubbleOtpCodes(b).forEach(c => out.push(c));
                  });
                  return out;
                }

                function getLastIncomingBubbleKey() {
                  const incoming = getActiveIncomingBubbles();
                  if (incoming.length === 0) return '';
                  return getIncomingBubbleKey(incoming[incoming.length - 1], incoming.length - 1);
                }

                function getIncomingBubblesAfterKey(prevKey) {
                  const incoming = getActiveIncomingBubbles();
                  if (incoming.length === 0) return [];
                  if (!prevKey) return incoming;
                  for (let i = incoming.length - 1; i >= 0; i--) {
                    const k = getIncomingBubbleKey(incoming[i], i);
                    if (k === prevKey) {
                      return incoming.slice(i + 1);
                    }
                  }
                  if (prevKey.startsWith('mid:')) {
                    const prevMid = Number(prevKey.slice(4));
                    if (!isNaN(prevMid) && prevMid > 0) {
                      return incoming.filter(b => {
                        const rawMid = b.getAttribute('data-mid') || b.dataset?.mid || b.querySelector('[data-mid]')?.getAttribute('data-mid') || '';
                        const curMid = Number(rawMid);
                        return !isNaN(curMid) && curMid > prevMid;
                      });
                    }
                  }
                  if (prevKey.startsWith('idx:')) {
                    const parts = prevKey.split(':');
                    const prevIdx = parseInt(parts[1], 10);
                    if (!isNaN(prevIdx) && incoming.length > prevIdx + 1) {
                      return incoming.slice(prevIdx + 1);
                    }
                  }
                  return [];
                }

                function isInFreshBubblesOrKeyboard(el, sinceKey, fallbackRecentCount = 1) {
                  if (!el) return false;
                  if (el.closest('.reply-keyboard, .ReplyKeyboard, .chat-input, .chat-input-wrapper')) return true;
                  if (sinceKey) {
                    const fresh = getIncomingBubblesAfterKey(sinceKey);
                    return fresh.some(b => b.contains(el));
                  }
                  return isInRecentBubblesOrKeyboard(el, fallbackRecentCount);
                }

                function findTelegramButtonByMatcher(matcherFn, recentCount = 4) {
                  const elements = document.querySelectorAll(
                    '.reply-keyboard button, .reply-keyboard .reply-markup-button, .ReplyKeyboard button, .reply-markup button, .reply-markup-button, button, div[role="button"]'
                  );
                  const matches = [...new Set(elements)].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInRecentBubblesOrKeyboard(el, recentCount)) return false;
                    const txt = getButtonTextWithEmoji(el);
                    return matcherFn(txt, el);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function findTelegramButtonAfterKey(matcherFn, sinceKey, fallbackRecentCount = 1) {
                  const elements = document.querySelectorAll(
                    '.reply-keyboard button, .reply-keyboard .reply-markup-button, .ReplyKeyboard button, .reply-markup button, .reply-markup-button, button, div[role="button"]'
                  );
                  const matches = [...new Set(elements)].filter(el => {
                    if (!isRealTelegramButton(el)) return false;
                    if (!isInFreshBubblesOrKeyboard(el, sinceKey, fallbackRecentCount)) return false;
                    const txt = getButtonTextWithEmoji(el);
                    return matcherFn(txt, el);
                  });
                  if (matches.length === 0) return null;
                  matches.sort((a, b) => b.getBoundingClientRect().top - a.getBoundingClientRect().top);
                  return matches[0];
                }

                function findMmxTasksButton() {
                  return findTelegramButtonByMatcher(txt => {
                    const low = txt.toLowerCase();
                    if (low.includes('twitter') || low.includes('facebook') || low.includes('tiktok') || low.includes('insta')) return false;
                    return /\btasks?\b/i.test(txt);
                  }, 4);
                }

                function findMmxTwitterTaskButton() {
                  return findTelegramButtonByMatcher(txt => /twitter\s*task/i.test(txt), 4);
                }

                function findMmxTwitter2faCookButton() {
                  return findTelegramButtonByMatcher(txt => {
                    const low = txt.toLowerCase();
                    return low.includes('twitter') && low.includes('2fa') && low.includes('cook');
                  }, 4);
                }

                function findMmxBackButton() {
                  return findTelegramButtonByMatcher(txt => /\bback\b/i.test(txt) && !/2fa|task|twitter/i.test(txt), 3);
                }

                function findMmx2faSetButton() {
                  return findTelegramButtonByMatcher(txt => {
                    const low = txt.toLowerCase();
                    if (low.includes('twitter') || low.includes('extra 2fa') || low.includes('cook') || low.includes('2fa+')) return false;
                    return /set\s*2fa|2fa\s*set/i.test(txt);
                  }, 4);
                }

                function findAccountCreationDoneButton() {
                  return findTelegramButtonByMatcher(txt => /account\s*creation\s*done/i.test(txt), 4);
                }

                function findTakslyCookieCategoryButton() {
                  return findTelegramButtonByMatcher(txt => {
                    if (/create\s*twitter|create\s*inst|2fa/i.test(txt)) return false;
                    const hasPrice = /\$\s*\d+\.\d+/i.test(txt);
                    const hasCookieEmoji = txt.includes('\uD83C\uDF6A') || /cookie/i.test(txt);
                    return hasCookieEmoji && hasPrice;
                  }, 4) || findTelegramButtonByMatcher(txt => {
                    if (/create\s*twitter|create\s*inst|2fa|facebook|twitter|instagram|tiktok/i.test(txt)) return false;
                    return txt.includes('\uD83C\uDF6A');
                  }, 4);
                }

                function findTakslyCreateTwitter2faButton() {
                  return findTelegramButtonByMatcher(txt => {
                    return /create\s*twitter\s*\(?\s*2fa\s*\)?/i.test(txt) || (/create\s*twitter/i.test(txt) && /2fa/i.test(txt));
                  }, 4);
                }

                function findGetExtra2faCodeButton() {
                  return findTelegramButtonByMatcher(txt => {
                    return /get\s*extra\s*2fa\s*code/i.test(txt) || (/extra\s*2fa/i.test(txt) && /email/i.test(txt));
                  }, 4);
                }

                function findSignupGetCodeButton() {
                  return findTelegramButtonByMatcher(txt => {
                    return /get\s*code/i.test(txt) && !/extra\s*2fa/i.test(txt);
                  }, 4);
                }

                function parseXCredentialsFromText(text) {
                  if (!text) return null;
                  const uMatch = text.match(/Username:\s*@?([A-Za-z0-9_.-]+)/i);
                  const pMatch = text.match(/Password:\s*([^\s\r\n]+)/i);
                  if (uMatch && pMatch && uMatch[1] && pMatch[1]) {
                    return { username: uMatch[1].trim(), password: pMatch[1].trim() };
                  }
                  return null;
                }

                function parseEmailFromText(text) {
                  if (!text) return '';
                  const m = text.match(/Email:\s*([a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,})/i);
                  return m && m[1] ? m[1].trim() : '';
                }

                async function executeXStepWithVerify(stepName, findBtnFn, isConfirmedFn, fastPoll, myToken) {
                  logTg('xAuto searching: ' + stepName);
                  const pollDelay = fastPoll ? 100 : 350;
                  const maxSearch = fastPoll ? 120 : 120;
                  const isFinalStartStep = /Final Start/i.test(stepName);
                  const isCancelReturnTaskStep = /Tasks \/ Cancel/i.test(stepName);

                  let btn = null;
                  let slashStartSent = false;
                  let noBtnSince = Date.now();
                  for (let i = 0; i < maxSearch; i++) {
                    if (!isXAutoActive(myToken)) return false;
                    if (isConfirmedFn()) return true;
                    const activeChatTxt = getActiveChatContainer()?.innerText || '';
                    if (isCancelReturnTaskStep && activeChatTxt.includes('Updating')) {
                      noBtnSince = Date.now();
                      await sleep(pollDelay);
                      continue;
                    }
                    if (isCancelReturnTaskStep && hasAnyCancelReturnOrTaskButton()) {
                      noBtnSince = Date.now();
                    }
                    btn = findBtnFn();
                    if (btn) break;
                    ensureReplyKeyboardVisibleIfCollapsed();
                    if (isCancelReturnTaskStep && !slashStartSent && !hasAnyCancelReturnOrTaskButton()) {
                      if ((Date.now() - noBtnSince) >= 2000) {
                        slashStartSent = true;
                        logTg('xAuto ' + stepName + ': no Cancel/Return/Task button after 2s -> sending /start...', 'WARN');
                        await sendTextRobustF2('/start', myToken);
                        await waitForMessageDelivery(4000, myToken);
                        noBtnSince = Date.now();
                        continue;
                      }
                    }
                    await sleep(pollDelay);
                  }
                  if (!btn) {
                    if (isConfirmedFn()) return true;
                    logTg('xAuto ' + stepName + ' not found.', 'ERROR');
                    return false;
                  }

                  for (let attempt = 1; attempt <= 20; attempt++) {
                    if (!isXAutoActive(myToken)) return false;
                    if (isConfirmedFn()) {
                      logTg('xAuto ' + stepName + ' confirmed!', 'SUCCESS');
                      return true;
                    }
                    btn = findBtnFn();
                    if (!btn) {
                      await sleep(600);
                      continue;
                    }
                    await sleep(120);
                    const incomingSnapBeforeClick = isFinalStartStep ? getLastIncomingSnapKeyAndText() : null;
                    tapTelegramButton(btn, attempt % 3 === 0);
                    await waitForMessageDelivery(4500, myToken);
                    for (let w = 0; w < 18; w++) {
                      if (!isXAutoActive(myToken)) return false;
                      await sleep(250);
                      if (isConfirmedFn()) {
                        logTg('xAuto ' + stepName + ' confirmed!', 'SUCCESS');
                        return true;
                      }
                      if (isFinalStartStep && incomingSnapBeforeClick) {
                        const rateWaitSec = detectFreshRateLimitWaitSec(incomingSnapBeforeClick);
                        if (rateWaitSec > 0) {
                          logTg('xAuto ' + stepName + ': rate limit (' + rateWaitSec + 's) -> waiting ' + rateWaitSec + 's to re-click Start button...', 'WARN');
                          const waitUntil = Date.now() + (rateWaitSec * 1000) + 350;
                          while (Date.now() < waitUntil) {
                            if (!isXAutoActive(myToken)) return false;
                            if (isConfirmedFn()) {
                              logTg('xAuto ' + stepName + ' confirmed!', 'SUCCESS');
                              return true;
                            }
                            await sleep(250);
                          }
                          break;
                        }
                      }
                    }
                  }
                  return false;
                }

                async function runXMasterMineCredsFlow(myToken) {
                  const mmxTerms = ['master mine income x', 'master mine', 'master_mine_income_1bot'];
                  logTg('xAuto: Opening @Master_MIne_Income_1BOT...', 'INFO');
                  const switched = await switchToBotChat('Master_MIne_Income_1BOT', mmxTerms, myToken, 'Master Mine Income X');
                  if (!switched || !(await waitForBotChatReady(mmxTerms, myToken))) {
                    setTimeout(() => { window.__tgLastXCycleId = -1; }, 1500);
                    return;
                  }

                  let tasksClickedThisCycle = false;
                  let afterTasksKey = '';
                  let afterTwitterTaskKey = '';
                  let cancelClickedOnce = false;
                  let tasksAttempts = 0;

                  const findFreshTwitterTask = () => findTelegramButtonAfterKey(
                    txt => /twitter\s*task/i.test(txt),
                    afterTasksKey,
                    1
                  );
                  const findFresh2faCook = () => findTelegramButtonAfterKey(
                    txt => {
                      const low = txt.toLowerCase();
                      return low.includes('twitter') && low.includes('2fa') && low.includes('cook');
                    },
                    afterTwitterTaskKey || afterTasksKey,
                    1
                  );

                  // Start fresh from Tasks -> Twitter Task -> Twitter 2FA+Cook; never reuse old cycle inline buttons
                  for (let i = 0; i < 45; i++) {
                    if (!isXAutoActive(myToken)) return;
                    ensureReplyKeyboardVisibleIfCollapsed();

                    if (tasksClickedThisCycle) {
                      const t2faBtn = findFresh2faCook();
                      if (t2faBtn) {
                        break;
                      }
                      const twitterTaskBtn = findFreshTwitterTask();
                      if (twitterTaskBtn) {
                        const keyBeforeTwTask = getLastIncomingBubbleKey();
                        logTg('xAuto MMX: Twitter Task visible, clicking...', 'INFO');
                        tapTelegramButton(twitterTaskBtn, i % 3 === 2);
                        await waitForMessageDelivery(4000, myToken);
                        let got2faMenu = false;
                        for (let w = 0; w < 30; w++) {
                          if (!isXAutoActive(myToken)) return;
                          afterTwitterTaskKey = keyBeforeTwTask;
                          if (findFresh2faCook()) {
                            got2faMenu = true;
                            await sleep(250);
                            break;
                          }
                          await sleep(250);
                        }
                        if (got2faMenu) break;
                        continue;
                      }
                    }

                    const tasksBtn = findMmxTasksButton();
                    if (!tasksClickedThisCycle && tasksBtn && (tasksAttempts < 2 || cancelClickedOnce)) {
                      tasksAttempts++;
                      const keyBeforeTasks = getLastIncomingBubbleKey();
                      logTg('xAuto MMX: Clicking Tasks...', 'INFO');
                      tapTelegramButton(tasksBtn, i % 3 === 2);
                      await waitForMessageDelivery(4000, myToken);
                      for (let w = 0; w < 28; w++) {
                        if (!isXAutoActive(myToken)) return;
                        afterTasksKey = keyBeforeTasks;
                        if (findFresh2faCook() || findFreshTwitterTask()) {
                          tasksClickedThisCycle = true;
                          break;
                        }
                        await sleep(250);
                      }
                      if (tasksClickedThisCycle) continue;
                    }

                    // If Tasks is not visible (e.g. stuck on old unfinished Set 2FA or submenu), exit via Cancel / Menu / Back
                    if (!tasksClickedThisCycle && !tasksBtn) {
                      const latest2faBtn = findFresh2faCook();
                      if (latest2faBtn) {
                        tasksClickedThisCycle = true;
                        break;
                      }
                      const latestTwBtn = findFreshTwitterTask();
                      if (latestTwBtn) {
                        tasksClickedThisCycle = true;
                        continue;
                      }
                      if (!cancelClickedOnce) {
                        const resetBtn = findCancelButton() || findReturnToMainMenuButton() || findMmxBackButton();
                        if (resetBtn) {
                          cancelClickedOnce = true;
                          tasksAttempts = 0;
                          logTg('xAuto MMX: Returning to main menu before Tasks...', 'WARN');
                          tapTelegramButton(resetBtn, false);
                          await waitForMessageDelivery(4000, myToken);
                          await sleep(600);
                          continue;
                        }
                      }
                    } else if (!tasksClickedThisCycle && !cancelClickedOnce && tasksAttempts >= 2) {
                      const resetBtn = findCancelButton() || findReturnToMainMenuButton() || findMmxBackButton();
                      if (resetBtn) {
                        cancelClickedOnce = true;
                        tasksAttempts = 0;
                        logTg('xAuto MMX: Clicking Cancel/Menu before Tasks...', 'WARN');
                        tapTelegramButton(resetBtn, false);
                        await waitForMessageDelivery(4000, myToken);
                        await sleep(600);
                        continue;
                      }
                    }
                    await sleep(400);
                  }

                  if (!isXAutoActive(myToken)) return;

                  // Snapshot strictly BEFORE clicking Twitter 2FA+Cook so we NEVER read old Username/Password
                  const lastIncomingKeyBeforeCreds = getLastIncomingBubbleKey();

                  const clicked2faCook = await executeXStepWithVerify(
                    'Twitter 2FA+Cook',
                    () => (isActiveChatMatching(mmxTerms) || /twitter\s*tasks/i.test(getChatAreaText())) ? findFresh2faCook() : null,
                    () => {
                      const freshBubbles = getIncomingBubblesAfterKey(lastIncomingKeyBeforeCreds);
                      for (const b of freshBubbles) {
                        if (parseXCredentialsFromText(b.innerText || b.textContent || '')) return true;
                      }
                      return false;
                    },
                    true,
                    myToken
                  );
                  if (!clicked2faCook || !isXAutoActive(myToken)) {
                    const cancelStuck = findCancelButton();
                    if (cancelStuck) {
                      tapTelegramButton(cancelStuck, false);
                      await sleep(500);
                    }
                    setTimeout(() => { window.__tgLastXCycleId = -1; }, 1500);
                    return;
                  }

                  // Extract strictly from newly arrived incoming bubbles after click
                  let captured = null;
                  for (let i = 0; i < 40; i++) {
                    if (!isXAutoActive(myToken)) return;
                    const freshBubbles = getIncomingBubblesAfterKey(lastIncomingKeyBeforeCreds);
                    for (let bIdx = freshBubbles.length - 1; bIdx >= 0; bIdx--) {
                      const c = parseXCredentialsFromText(freshBubbles[bIdx].innerText || freshBubbles[bIdx].textContent || '');
                      if (c) {
                        captured = c;
                        break;
                      }
                    }
                    if (captured) break;
                    await sleep(300);
                  }

                  if (!captured) {
                    logTg('xAuto MMX: Failed to capture fresh Username/Password.', 'ERROR');
                    const cancelStuck = findCancelButton();
                    if (cancelStuck) {
                      tapTelegramButton(cancelStuck, false);
                      await sleep(500);
                    }
                    setTimeout(() => { window.__tgLastXCycleId = -1; }, 1500);
                    return;
                  }

                  logTg('xAuto MMX captured @' + captured.username + ' -> Switching to Taksly Bot', 'SUCCESS');
                  if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onXCredentialsCaptured === 'function') {
                    window.AndroidTgBridge.onXCredentialsCaptured(captured.username, captured.password);
                  }
                  await sleep(300);
                  await runXTakslyEmailFlow(myToken);
                }

                async function runXTakslyEmailFlow(myToken) {
                  const takslyTerms = ['taksly', 'taskl1', 'taskl1_bot'];
                  logTg('xAuto: Switching to Taksly Bot...', 'INFO');
                  const switched = await switchToBotChat('Taskl1_bot', takslyTerms, myToken, 'Taksly');
                  if (!switched || !(await waitForBotChatReady(takslyTerms, myToken))) {
                    setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                    return;
                  }

                  let afterTakslyTasksKey = getLastIncomingBubbleKey();
                  let afterCookieKey = '';
                  let afterCreateKey = '';

                  const findFreshTakslyCookie = () => findTelegramButtonAfterKey(
                    txt => {
                      if (/create\s*twitter|create\s*inst|2fa/i.test(txt)) return false;
                      const hasPrice = /\$\s*\d+\.\d+/i.test(txt);
                      const hasCookieEmoji = txt.includes('\uD83C\uDF6A') || /cookie/i.test(txt);
                      return hasCookieEmoji && hasPrice;
                    },
                    afterTakslyTasksKey,
                    1
                  ) || findTelegramButtonAfterKey(
                    txt => {
                      if (/create\s*twitter|create\s*inst|2fa|facebook|twitter|instagram|tiktok/i.test(txt)) return false;
                      return txt.includes('\uD83C\uDF6A');
                    },
                    afterTakslyTasksKey,
                    1
                  );

                  const findFreshTakslyCreateTwitter = () => findTelegramButtonAfterKey(
                    txt => /create\s*twitter\s*\(?\s*2fa\s*\)?/i.test(txt) || (/create\s*twitter/i.test(txt) && /2fa/i.test(txt)),
                    afterCookieKey || afterTakslyTasksKey,
                    1
                  );

                  const findFreshTakslyStart = () => findTelegramButtonAfterKey(
                    txt => {
                      if (!txt || txt.startsWith('/') || /\/start/i.test(txt)) return false;
                      return txt === 'Start' || /^Start$/i.test(txt) || /^(?!\/)\S*\s*Start$/i.test(txt);
                    },
                    afterCreateKey || afterCookieKey || afterTakslyTasksKey,
                    1
                  );

                  const hasFreshTakslyMenu = () =>
                    isActiveChatMatching(takslyTerms) &&
                    (!!findFreshTakslyCookie() || !!findFreshTakslyCreateTwitter() || !!findFreshTakslyStart());

                  // Always start Taksly fresh from Tasks (or Return to main menu / Cancel if Tasks is hidden)
                  if (findTasksButton() || !hasFreshTakslyMenu()) {
                    afterTakslyTasksKey = getLastIncomingBubbleKey();
                    const stepTasksOk = await executeXStepWithVerify(
                      'Tasks / Cancel / Main menu (Taksly)',
                      () => {
                        if (!isActiveChatMatching(takslyTerms)) return null;
                        const t = findTasksButton();
                        if (t) return t;
                        const r = findReturnToMainMenuButton();
                        if (r) return r;
                        return findCancelButton();
                      },
                      () => hasFreshTakslyMenu(),
                      false,
                      myToken
                    );
                    if (!stepTasksOk || !isXAutoActive(myToken)) {
                      setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                      return;
                    }
                  }

                  if (findFreshTakslyCookie() && !findFreshTakslyCreateTwitter() && !findFreshTakslyStart()) {
                    afterCookieKey = getLastIncomingBubbleKey();
                    const stepCookieOk = await executeXStepWithVerify(
                      'Cookie ($0.0...) (Taksly)',
                      () => isActiveChatMatching(takslyTerms) ? findFreshTakslyCookie() : null,
                      () => isActiveChatMatching(takslyTerms) && (!!findFreshTakslyCreateTwitter() || !!findFreshTakslyStart()),
                      false,
                      myToken
                    );
                    if (!stepCookieOk || !isXAutoActive(myToken)) {
                      setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                      return;
                    }
                  }

                  if (findFreshTakslyCreateTwitter() && !findFreshTakslyStart()) {
                    afterCreateKey = getLastIncomingBubbleKey();
                    const stepCreateOk = await executeXStepWithVerify(
                      'Create Twitter(2FA)',
                      () => isActiveChatMatching(takslyTerms) ? findFreshTakslyCreateTwitter() : null,
                      () => isActiveChatMatching(takslyTerms) && !!findFreshTakslyStart(),
                      false,
                      myToken
                    );
                    if (!stepCreateOk || !isXAutoActive(myToken)) {
                      setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                      return;
                    }
                  }

                  // Snapshot BEFORE clicking Start so we NEVER reuse an old email
                  const lastIncomingKeyBeforeStart = getLastIncomingBubbleKey();

                  const stepStartOk = await executeXStepWithVerify(
                    'Final Start (Taksly X)',
                    () => isActiveChatMatching(takslyTerms) ? findFreshTakslyStart() : null,
                    () => {
                      if (!isActiveChatMatching(takslyTerms)) return false;
                      const freshBubbles = getIncomingBubblesAfterKey(lastIncomingKeyBeforeStart);
                      for (const b of freshBubbles) {
                        if (parseEmailFromText(b.innerText || b.textContent || '')) return true;
                      }
                      return false;
                    },
                    true,
                    myToken
                  );
                  if (!stepStartOk || !isXAutoActive(myToken)) {
                    setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                    return;
                  }

                  logTg('xAuto: Waiting for fresh Email after Start...', 'INFO');
                  for (let i = 0; i < 45; i++) {
                    if (!isXAutoActive(myToken)) return;
                    let latestEmail = '';
                    const freshBubbles = getIncomingBubblesAfterKey(lastIncomingKeyBeforeStart);
                    for (let bIdx = freshBubbles.length - 1; bIdx >= 0; bIdx--) {
                      const e = parseEmailFromText(freshBubbles[bIdx].innerText || freshBubbles[bIdx].textContent || '');
                      if (e) {
                        latestEmail = e;
                        break;
                      }
                    }
                    if (latestEmail) {
                      const st = readBridgeState();
                      const existingBlocked = Array.isArray(st.xBlockedOtps) ? st.xBlockedOtps : [];
                      const blockedSet = new Set([
                        ...existingBlocked,
                        ...getAllActiveIncomingOtpCodesX(),
                        ...extractSixDigitCodesFromText(getChatAreaText())
                      ]);
                      logTg('xAuto captured fresh Email: ' + latestEmail + ' -> Opening X mobile browser', 'SUCCESS');
                      if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onXEmailCaptured === 'function') {
                        window.AndroidTgBridge.onXEmailCaptured(latestEmail, JSON.stringify([...blockedSet]));
                      }
                      return;
                    }
                    await sleep(300);
                  }
                }

                function isActiveChatUpdatingX() {
                  const scope = getActiveChatContainer();
                  const topbar = scope ? scope.querySelector('.topbar, .chat-info') : null;
                  const txt = topbar ? (topbar.innerText || topbar.textContent || '') : '';
                  return /\bupdating\b/i.test(txt);
                }

                function getIncomingBubblesAfterLastOtpRequestX(isExtra2fa) {
                  const scopes = [];
                  const active = getActiveChatContainer();
                  if (active) scopes.push(active);
                  document.querySelectorAll('.chat.active, #column-center .chat').forEach(el => {
                    if (el && el.isConnected && !scopes.includes(el)) scopes.push(el);
                  });
                  if (scopes.length === 0) scopes.push(document);

                  const reqRegex = isExtra2fa ? /get\s*extra\s*2fa\s*code/i : /get\s*code/i;
                  for (const scope of scopes) {
                    const allBubbles = [...scope.querySelectorAll('.bubble')].filter(b =>
                      b.isConnected && !b.classList.contains('service') && !b.classList.contains('is-date')
                    );
                    let lastReqIdx = -1;
                    for (let i = allBubbles.length - 1; i >= 0; i--) {
                      const b = allBubbles[i];
                      if (!b.classList.contains('is-out')) continue;
                      const txt = (b.innerText || b.textContent || '').replace(/\s+/g, ' ').trim();
                      if (reqRegex.test(txt) && (isExtra2fa || !/extra\s*2fa/i.test(txt))) {
                        lastReqIdx = i;
                        break;
                      }
                    }
                    if (lastReqIdx >= 0) {
                      return allBubbles.slice(lastReqIdx + 1).filter(b => !b.classList.contains('is-out'));
                    }
                  }
                  return [];
                }

                function buildBlockedXCodeSetFromState(st) {
                  const savedBlocked = Array.isArray(st && st.xBlockedOtps) ? st.xBlockedOtps : [];
                  return new Set(
                    [
                      st && st.xSignupOtp,
                      st && st.xLastFilledSignupOtp,
                      st && st.x2faOtp,
                      st && st.xLastFilled2faOtp,
                      ...savedBlocked
                    ].filter(c => /^[0-9]{6}$/.test(String(c)))
                  );
                }

                function scanAndSubmitXOtpIfPresent() {
                  const st = readBridgeState();
                  if (!st || !st.xAutoEnabled) return false;
                  if (st.xPhase !== 'NEED_X_2FA_OTP' && st.xPhase !== 'NEED_X_SIGNUP_OTP') return false;
                  const isExtra2fa = st.xPhase === 'NEED_X_2FA_OTP';
                  const afterReq = getIncomingBubblesAfterLastOtpRequestX(isExtra2fa);
                  if (!afterReq || afterReq.length === 0) return false;
                  const blocked = buildBlockedXCodeSetFromState(st);
                  const readyCodes = [];
                  afterReq.forEach(b => {
                    extractXBubbleOtpCodes(b).forEach(c => {
                      if (!blocked.has(c)) readyCodes.push(c);
                    });
                  });
                  if (readyCodes.length === 0) return false;
                  const otp = readyCodes[readyCodes.length - 1];
                  blocked.add(otp);
                  logTg((isExtra2fa ? 'Captured 2FA OTP: ' : 'Captured X Signup OTP: ') + otp, 'SUCCESS');
                  if (isExtra2fa) {
                    if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onX2faOtpCaptured === 'function') {
                      window.AndroidTgBridge.onX2faOtpCaptured(otp, JSON.stringify([...blocked]));
                      return true;
                    }
                  } else {
                    if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onXSignupOtpCaptured === 'function') {
                      window.AndroidTgBridge.onXSignupOtpCaptured(otp, JSON.stringify([...blocked]));
                      return true;
                    }
                  }
                  return false;
                }

                async function runXTakslyXOtpFlow(isExtra2fa, myToken) {
                  if (scanAndSubmitXOtpIfPresent()) return;
                  const takslyTerms = ['taksly', 'taskl1', 'taskl1_bot'];
                  logTg(isExtra2fa ? 'xAuto: Switching to Taksly for extra 2FA OTP...' : 'xAuto: Switching to Taksly for X signup OTP...', 'INFO');
                  const switched = await switchToBotChat('Taskl1_bot', takslyTerms, myToken, 'Taksly');
                  if (!switched || !(await waitForBotChatReady(takslyTerms, myToken))) {
                    setTimeout(() => {
                      window.__tgLastXPhase = '';
                      window.__tgLastXRetryNonce = -1;
                    }, 1500);
                    return;
                  }

                  if (scanAndSubmitXOtpIfPresent()) return;

                  const st = readBridgeState();
                  const persistedBlocked = buildBlockedXCodeSetFromState(st);

                  // If Taksly already replied with a fresh unblocked OTP after our latest request bubble, capture it right away!
                  const existingAfterReq = getIncomingBubblesAfterLastOtpRequestX(isExtra2fa);
                  if (existingAfterReq.length > 0) {
                    const readyCodes = [];
                    existingAfterReq.forEach(b => {
                      extractXBubbleOtpCodes(b).forEach(c => {
                        if (!persistedBlocked.has(c)) readyCodes.push(c);
                      });
                    });
                    if (readyCodes.length > 0) {
                      const alreadyArrivedOtp = readyCodes[readyCodes.length - 1];
                      persistedBlocked.add(alreadyArrivedOtp);
                      logTg((isExtra2fa ? 'Captured existing 2FA OTP: ' : 'Captured existing X Signup OTP: ') + alreadyArrivedOtp, 'SUCCESS');
                      if (isExtra2fa) {
                        if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onX2faOtpCaptured === 'function') {
                          window.AndroidTgBridge.onX2faOtpCaptured(alreadyArrivedOtp, JSON.stringify([...persistedBlocked]));
                        }
                      } else {
                        if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onXSignupOtpCaptured === 'function') {
                          window.AndroidTgBridge.onXSignupOtpCaptured(alreadyArrivedOtp, JSON.stringify([...persistedBlocked]));
                        }
                      }
                      return;
                    }
                  }

                  const blockedOldCodes = new Set(persistedBlocked);
                  const allOtpsBefore = getAllActiveIncomingOtpCodesX();
                  allOtpsBefore.forEach(c => blockedOldCodes.add(c));

                  if (window.AndroidTgBridge && typeof window.AndroidTgBridge.updateXBlockedOtps === 'function') {
                    window.AndroidTgBridge.updateXBlockedOtps(JSON.stringify([...blockedOldCodes]));
                  }

                  const countOutgoingExtra2faReqs = () => {
                    const scope = getActiveChatContainer() || document;
                    return [...scope.querySelectorAll('.bubble.is-out')].filter(b =>
                      /get\s*extra\s*2fa\s*code/i.test((b.innerText || b.textContent || '').replace(/\s+/g, ' '))
                    ).length;
                  };

                  let lastIncomingKeyBeforeClick = getLastIncomingBubbleKey();
                  let snapshotBeforeClick = getChatSnapshotCount();
                  let codeCountBeforeClick = allOtpsBefore.length;
                  let outReqCountBeforeClick = countOutgoingExtra2faReqs();

                  let codeBtn = null;
                  for (let i = 0; i < 30; i++) {
                    if (!isXAutoActive(myToken)) return;
                    if (scanAndSubmitXOtpIfPresent()) return;
                    codeBtn = isExtra2fa ? findGetExtra2faCodeButton() : findSignupGetCodeButton();
                    if (codeBtn && codeBtn.getClientRects().length > 0) break;
                    ensureReplyKeyboardVisibleIfCollapsed();
                    await sleep(600);
                  }

                  let clickedAt = Date.now();
                  if (codeBtn) {
                    if (isExtra2fa) {
                      logTg('xAuto: Waiting 2s before clicking Get extra 2FA code from email...', 'INFO');
                      await sleep(2000);
                      if (!isXAutoActive(myToken)) return;
                      if (scanAndSubmitXOtpIfPresent()) return;
                      codeBtn = findGetExtra2faCodeButton() || codeBtn;
                    } else {
                      await sleep(180);
                    }
                    const latestBeforeClick = getAllActiveIncomingOtpCodesX();
                    latestBeforeClick.forEach(c => blockedOldCodes.add(c));
                    if (window.AndroidTgBridge && typeof window.AndroidTgBridge.updateXBlockedOtps === 'function') {
                      window.AndroidTgBridge.updateXBlockedOtps(JSON.stringify([...blockedOldCodes]));
                    }
                    lastIncomingKeyBeforeClick = getLastIncomingBubbleKey();
                    snapshotBeforeClick = getChatSnapshotCount();
                    codeCountBeforeClick = latestBeforeClick.length;
                    outReqCountBeforeClick = countOutgoingExtra2faReqs();
                    clickedAt = Date.now();
                    logTg(isExtra2fa ? 'xAuto: Clicking Get extra 2FA code from email...' : 'xAuto: Clicking Get code...', 'SUCCESS');
                    tapTelegramButton(codeBtn, false);
                    await waitForMessageDelivery(6000, myToken);
                  } else {
                    logTg(isExtra2fa ? 'Get extra 2FA code button not found; listening...' : 'Get code button not found; listening...', 'WARN');
                  }

                  let sameCodeRetries = 0;
                  const MAX_SAME_CODE_RETRIES = 12;

                  for (let attempt = 0; attempt < 110; attempt++) {
                    if (!isXAutoActive(myToken)) return;
                    if (Date.now() - clickedAt < 1000) {
                      await sleep(350);
                      continue;
                    }

                    const hasNewOutReq = !isExtra2fa || countOutgoingExtra2faReqs() > outReqCountBeforeClick;
                    const afterReqBubbles = hasNewOutReq ? getIncomingBubblesAfterLastOtpRequestX(isExtra2fa) : [];
                    const afterReqAllCodes = [];
                    const afterReqCodes = [];
                    afterReqBubbles.forEach(b => {
                      extractXBubbleOtpCodes(b).forEach(c => {
                        afterReqAllCodes.push(c);
                        if (!blockedOldCodes.has(c)) afterReqCodes.push(c);
                      });
                    });
                    if (afterReqCodes.length > 0) {
                      const directOtp = afterReqCodes[afterReqCodes.length - 1];
                      blockedOldCodes.add(directOtp);
                      logTg((isExtra2fa ? 'Fresh 2FA OTP: ' : 'Fresh X Signup OTP: ') + directOtp, 'SUCCESS');
                      if (isExtra2fa) {
                        if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onX2faOtpCaptured === 'function') {
                          window.AndroidTgBridge.onX2faOtpCaptured(directOtp, JSON.stringify([...blockedOldCodes]));
                        }
                      } else {
                        if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onXSignupOtpCaptured === 'function') {
                          window.AndroidTgBridge.onXSignupOtpCaptured(directOtp, JSON.stringify([...blockedOldCodes]));
                        }
                      }
                      return;
                    }

                    if (isActiveChatUpdatingX() && attempt < 6) {
                      await sleep(700);
                      continue;
                    }

                    const freshBubbles = getIncomingBubblesAfterKey(lastIncomingKeyBeforeClick);
                    const freshBubbleCodes = [];
                    freshBubbles.forEach(b => {
                      extractXBubbleOtpCodes(b).forEach(c => freshBubbleCodes.push(c));
                    });

                    const freshFromNewBubbles = freshBubbleCodes.filter(c => !blockedOldCodes.has(c));
                    const currentSnapshot = getChatSnapshotCount();
                    const allCurrentCodes = getAllActiveIncomingOtpCodesX();
                    const chatChanged = currentSnapshot !== snapshotBeforeClick || freshBubbles.length > 0 || afterReqBubbles.length > 0 || allCurrentCodes.length > codeCountBeforeClick;

                    let chosenOtp = freshFromNewBubbles.length > 0
                      ? freshFromNewBubbles[freshFromNewBubbles.length - 1]
                      : null;
                    if (!chosenOtp && chatChanged) {
                      const fallbackFresh = allCurrentCodes.filter(c => !blockedOldCodes.has(c));
                      if (fallbackFresh.length > 0) chosenOtp = fallbackFresh[fallbackFresh.length - 1];
                    }

                    if (chosenOtp && chatChanged) {
                      blockedOldCodes.add(chosenOtp);
                      logTg((isExtra2fa ? 'Fresh 2FA OTP: ' : 'Fresh X Signup OTP: ') + chosenOtp, 'SUCCESS');
                      if (isExtra2fa) {
                        if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onX2faOtpCaptured === 'function') {
                          window.AndroidTgBridge.onX2faOtpCaptured(chosenOtp, JSON.stringify([...blockedOldCodes]));
                        }
                      } else {
                        if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onXSignupOtpCaptured === 'function') {
                          window.AndroidTgBridge.onXSignupOtpCaptured(chosenOtp, JSON.stringify([...blockedOldCodes]));
                        }
                      }
                      return;
                    }

                    // If same 2FA code arrived again after clicking Get extra 2FA code from email, wait 2s and re-click
                    const repeatedReplyCodes = freshBubbleCodes.length > 0
                      ? freshBubbleCodes
                      : (hasNewOutReq ? afterReqAllCodes : []);
                    if (isExtra2fa && repeatedReplyCodes.length > 0 && sameCodeRetries < MAX_SAME_CODE_RETRIES) {
                      sameCodeRetries++;
                      const dupCode = repeatedReplyCodes[repeatedReplyCodes.length - 1];
                      logTg('xAuto: Same 2FA code (' + dupCode + ') received again; waiting 2s to re-click...', 'WARN');
                      await sleep(2000);
                      if (!isXAutoActive(myToken)) return;
                      if (scanAndSubmitXOtpIfPresent()) return;

                      let retryBtn = null;
                      for (let r = 0; r < 10; r++) {
                        if (!isXAutoActive(myToken)) return;
                        retryBtn = findGetExtra2faCodeButton();
                        if (retryBtn && retryBtn.getClientRects().length > 0) break;
                        ensureReplyKeyboardVisibleIfCollapsed();
                        await sleep(400);
                      }
                      if (retryBtn) {
                        const latestBeforeRetry = getAllActiveIncomingOtpCodesX();
                        latestBeforeRetry.forEach(c => blockedOldCodes.add(c));
                        if (window.AndroidTgBridge && typeof window.AndroidTgBridge.updateXBlockedOtps === 'function') {
                          window.AndroidTgBridge.updateXBlockedOtps(JSON.stringify([...blockedOldCodes]));
                        }
                        lastIncomingKeyBeforeClick = getLastIncomingBubbleKey();
                        snapshotBeforeClick = getChatSnapshotCount();
                        codeCountBeforeClick = latestBeforeRetry.length;
                        outReqCountBeforeClick = countOutgoingExtra2faReqs();
                        clickedAt = Date.now();
                        logTg('xAuto: Re-clicking Get extra 2FA code from email (retry ' + sameCodeRetries + ')...', 'SUCCESS');
                        tapTelegramButton(retryBtn, false);
                        await waitForMessageDelivery(6000, myToken);
                        attempt = -1;
                        continue;
                      }
                    }

                    await sleep(1100);
                  }
                  logTg('xAuto timeout waiting for fresh X OTP; will re-check.', 'WARN');
                  setTimeout(() => {
                    window.__tgLastXPhase = '';
                    window.__tgLastXRetryNonce = -1;
                  }, 1500);
                }

                async function runXMasterMineCompletionFlow(key2fa, cookies, myToken) {
                  const mmxTerms = ['master mine income x', 'master mine', 'master_mine_income_1bot'];
                  logTg('xAuto: Returning to @Master_MIne_Income_1BOT for 2FA Set & cookies...', 'INFO');
                  const switched = await switchToBotChat('Master_MIne_Income_1BOT', mmxTerms, myToken, 'Master Mine Income X');
                  if (!switched || !(await waitForBotChatReady(mmxTerms, myToken))) {
                    setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                    return;
                  }

                  // Step 1: Click "Set 2FA" / "2FA Set"
                  const lastKeyBefore2faSet = getLastIncomingBubbleKey();
                  const step2faSetOk = await executeXStepWithVerify(
                    'Set 2FA button',
                    () => isActiveChatMatching(mmxTerms) ? findMmx2faSetButton() : null,
                    () => {
                      if (!isActiveChatMatching(mmxTerms)) return false;
                      const fresh = getIncomingBubblesAfterKey(lastKeyBefore2faSet);
                      return fresh.some(b => /(?:provide|enter|send|paste|submit|type|give|reply).*?(?:2fa|secret|key)|(?:2fa|secret)\s*(?:key|code)/i.test(b.innerText || b.textContent || ''));
                    },
                    false,
                    myToken
                  );
                  if (!step2faSetOk || !isXAutoActive(myToken)) {
                    setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                    return;
                  }

                  // Step 2: Send 2FA key (XXXX XXXX XXXX XXXX)
                  const lastKeyBeforeSendingKey = getLastIncomingBubbleKey();
                  logTg('xAuto MMX: Sending 2FA key...', 'INFO');
                  const keySent = await sendTextRobustF2(key2fa, myToken);
                  if (!keySent || !isXAutoActive(myToken)) {
                    logTg('xAuto MMX: Failed sending 2FA key.', 'ERROR');
                    setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                    return;
                  }

                  // Wait for bot reply asking to paste Twitter account cookies
                  let readyForCookies = false;
                  for (let w = 0; w < 90; w++) {
                    if (!isXAutoActive(myToken)) return;
                    const fresh = getIncomingBubblesAfterKey(lastKeyBeforeSendingKey);
                    if (fresh.some(b => /paste.*cookies|send.*cookies|enter.*cookies|provide.*cookies|submit.*cookies|twitter.*cookies|account\s*cookies|\bcookies\b/i.test(b.innerText || b.textContent || ''))) {
                      readyForCookies = true;
                      break;
                    }
                    await sleep(400);
                  }
                  if (!readyForCookies || !isXAutoActive(myToken)) {
                    logTg('xAuto MMX: Timed out waiting for cookie prompt.', 'ERROR');
                    setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                    return;
                  }

                  // Step 3: Send X cookies
                  await sleep(300);
                  const lastKeyBeforeCookies = getLastIncomingBubbleKey();
                  logTg('xAuto MMX: Sending X cookies...', 'INFO');
                  const cookiesSent = await sendTextRobustF2(cookies, myToken);
                  if (!cookiesSent || !isXAutoActive(myToken)) {
                    logTg('xAuto MMX: Failed sending cookies.', 'ERROR');
                    setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                    return;
                  }

                  // Step 4: Wait for "Account Creation Done" button & click it
                  let doneBtn = null;
                  for (let i = 0; i < 120; i++) {
                    if (!isXAutoActive(myToken)) return;
                    doneBtn = findTelegramButtonAfterKey(
                      txt => /account\s*creation\s*done/i.test(txt),
                      lastKeyBeforeCookies,
                      2
                    ) || findAccountCreationDoneButton();
                    if (doneBtn) break;
                    await sleep(350);
                  }
                  if (!doneBtn || !isXAutoActive(myToken)) {
                    logTg('xAuto MMX: Account Creation Done button not found.', 'ERROR');
                    setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                    return;
                  }

                  const incomingBeforeDone = getActiveIncomingBubbles();
                  const initialIncomingCount = incomingBeforeDone.length;
                  const initialLastIncomingText = initialIncomingCount > 0
                    ? (incomingBeforeDone[initialIncomingCount - 1].innerText || incomingBeforeDone[initialIncomingCount - 1].textContent || '').replace(/\s+/g, ' ').trim()
                    : '';
                  const hadTasksBeforeDone = !!findMmxTasksButton();
                  const lastKeyBeforeDone = getLastIncomingBubbleKey();
                  const initialOutCount = countOutgoingBubblesInActiveChat();

                  logTg('xAuto MMX: Clicking Account Creation Done...', 'SUCCESS');
                  tapTelegramButton(doneBtn, false);

                  let doneConfirmed = false;
                  let retriedDone = false;
                  for (let w = 0; w < 180; w++) {
                    if (!isXAutoActive(myToken)) return;
                    await sleep(450);

                    const freshAfterDone = getIncomingBubblesAfterKey(lastKeyBeforeDone);
                    const hasNewConfirmation = freshAfterDone.some(b => {
                      const t = (b.innerText || b.textContent || '').replace(/\s+/g, ' ').trim();
                      return t.length > 0 && !/paste.*cookies|account\s*cookies/i.test(t);
                    });
                    const incomingNow = getActiveIncomingBubbles();
                    const lastIncomingNow = incomingNow.length > 0
                      ? (incomingNow[incomingNow.length - 1].innerText || incomingNow[incomingNow.length - 1].textContent || '').replace(/\s+/g, ' ').trim()
                      : '';
                    const hasModifiedReply = lastIncomingNow.length > 0 && lastIncomingNow !== initialLastIncomingText;
                    const tasksJustAppeared = !hadTasksBeforeDone && !!findMmxTasksButton();
                    if (hasNewConfirmation || incomingNow.length > initialIncomingCount || hasModifiedReply || tasksJustAppeared) {
                      doneConfirmed = true;
                      logTg('xAuto MMX: Account Creation Done confirmed! Clearing state & restarting from Tasks...', 'SUCCESS');
                      break;
                    }
                    if (!retriedDone && w === 16 && countOutgoingBubblesInActiveChat() === initialOutCount) {
                      const retryBtn = findTelegramButtonAfterKey(
                        txt => /account\s*creation\s*done/i.test(txt),
                        lastKeyBeforeCookies,
                        2
                      ) || findAccountCreationDoneButton();
                      if (retryBtn) {
                        retriedDone = true;
                        tapTelegramButton(retryBtn, true);
                      }
                    }
                  }

                  if (!doneConfirmed) {
                    logTg('xAuto MMX: Timed out waiting for Account Creation Done reply.', 'WARN');
                    setTimeout(() => { window.__tgLastXPhase = ''; }, 1500);
                    return;
                  }

                  if (window.AndroidTgBridge && typeof window.AndroidTgBridge.onXCompletedConfirmed === 'function') {
                    window.AndroidTgBridge.onXCompletedConfirmed();
                  }
                  readBridgeState();
                  window.__tgLastXCycleId = -1;
                  window.__tgLastXRetryNonce = -1;
                  window.__tgLastXPhase = '';
                  lastPhaseHandled = '';
                  lastHashHandled = '';
                  lastKbToggleAt = 0;
                  setTimeout(() => {
                    if (isXAutoActive() && typeof window.__tgCheckAndDispatch === 'function') {
                      window.__tgCheckAndDispatch();
                    }
                  }, 700);
                }

                let lastPhaseHandled = '';
                let lastHashHandled = '';

                window.__tgForceStartChain = async function() {
                  const st = readBridgeState();
                  if (!st.autoEnabled && !st.xAutoEnabled) return;
                  window.__tgRunToken++;
                  window.__tgBusy = false;
                  window.__tgLastCycleId = -1;
                  window.__tgLastXCycleId = -1;
                  window.__tgLastXRetryNonce = -1;
                  window.__tgLastXPhase = '';
                  lastPhaseHandled = '';
                  lastHashHandled = '';
                  window.__tgCheckAndDispatch();
                };

                window.__tgScanXOtpNow = function() {
                  try {
                    return scanAndSubmitXOtpIfPresent();
                  } catch (_) {
                    return false;
                  }
                };

                window.__tgCheckAndDispatch = async function() {
                  const st = readBridgeState();
                  if (!st.autoEnabled && !st.xAutoEnabled) return;

                  if (st.xAutoEnabled) {
                    const xPhase = st.xPhase || 'IDLE';
                    const xCid = typeof st.xCycleId === 'number' ? st.xCycleId : 0;
                    const xRetry = typeof st.x2faOtpRetryNonce === 'number' ? st.x2faOtpRetryNonce : 0;

                    if (xPhase === 'WAIT_MMX_CREDS' && xCid !== window.__tgLastXCycleId && window.__tgBusy) {
                      window.__tgRunToken++;
                      window.__tgBusy = false;
                    }
                    if (xPhase === 'NEED_X_2FA_OTP' && xRetry !== window.__tgLastXRetryNonce && window.__tgBusy) {
                      window.__tgRunToken++;
                      window.__tgBusy = false;
                    }
                    if (window.__tgBusy) return;

                    if (xPhase === 'SEND_MMX_2FA_AND_COOKIES' && st.x2faKey && st.xCookies) {
                      window.__tgLastXPhase = xPhase;
                      window.__tgBusy = true;
                      const myToken = ++window.__tgRunToken;
                      try {
                        await runXMasterMineCompletionFlow(st.x2faKey, st.xCookies, myToken);
                      } finally {
                        if (myToken === window.__tgRunToken) {
                          window.__tgBusy = false;
                        }
                      }
                      return;
                    }

                    if (xPhase === 'NEED_X_2FA_OTP') {
                      window.__tgLastXRetryNonce = xRetry;
                      window.__tgLastXPhase = xPhase;
                      window.__tgBusy = true;
                      const myToken = ++window.__tgRunToken;
                      try {
                        await runXTakslyXOtpFlow(true, myToken);
                      } finally {
                        if (myToken === window.__tgRunToken) {
                          window.__tgBusy = false;
                        }
                      }
                      return;
                    }

                    if (xPhase === 'NEED_X_SIGNUP_OTP') {
                      window.__tgLastXPhase = xPhase;
                      window.__tgBusy = true;
                      const myToken = ++window.__tgRunToken;
                      try {
                        await runXTakslyXOtpFlow(false, myToken);
                      } finally {
                        if (myToken === window.__tgRunToken) {
                          window.__tgBusy = false;
                        }
                      }
                      return;
                    }

                    if (xPhase === 'WAIT_TAKSLY_EMAIL' && st.xUsername && st.xPassword && !st.xEmail) {
                      window.__tgLastXPhase = xPhase;
                      window.__tgBusy = true;
                      const myToken = ++window.__tgRunToken;
                      try {
                        await runXTakslyEmailFlow(myToken);
                      } finally {
                        if (myToken === window.__tgRunToken) {
                          window.__tgBusy = false;
                        }
                      }
                      return;
                    }

                    if (xPhase === 'WAIT_MMX_CREDS' && xCid !== window.__tgLastXCycleId) {
                      window.__tgLastXCycleId = xCid;
                      window.__tgLastXPhase = xPhase;
                      window.__tgBusy = true;
                      const myToken = ++window.__tgRunToken;
                      try {
                        await runXMasterMineCredsFlow(myToken);
                      } finally {
                        if (myToken === window.__tgRunToken) {
                          window.__tgBusy = false;
                        }
                      }
                      return;
                    }
                    return;
                  }

                  if (!st.autoEnabled) return;

                  const hash = (location.hash || '').toLowerCase();
                  const phase = st.phase || 'IDLE';
                  const cid = typeof st.cycleId === 'number' ? st.cycleId : 0;
                  const refreshNonce = typeof st.igEmailRefreshNonce === 'number' ? st.igEmailRefreshNonce : 0;

                  if (phase === 'RUNNING_TASKL1' && cid !== window.__tgLastCycleId && window.__tgBusy) {
                    window.__tgRunToken++;
                    window.__tgBusy = false;
                  }
                  if (phase === 'REFRESH_PAYGO_EMAIL' && refreshNonce !== window.__tgLastEmailRefreshNonce && window.__tgBusy) {
                    window.__tgRunToken++;
                    window.__tgBusy = false;
                  }
                  if (window.__tgBusy) return;

                  // 1. Cookie submission takes highest priority
                  if (phase === 'SEND_COOKIES' && st.capturedCookies) {
                    window.__tgBusy = true;
                    const myToken = ++window.__tgRunToken;
                    try {
                      await runCookieSenderFlow(st.capturedCookies, myToken);
                    } finally {
                      if (myToken === window.__tgRunToken) {
                        window.__tgBusy = false;
                      }
                    }
                    return;
                  }

                  // 2. Refresh PayGo email after mail restriction (keep previous IG info)
                  if (phase === 'REFRESH_PAYGO_EMAIL' && refreshNonce !== window.__tgLastEmailRefreshNonce) {
                    window.__tgLastEmailRefreshNonce = refreshNonce;
                    lastPhaseHandled = phase;
                    window.__tgBusy = true;
                    const myToken = ++window.__tgRunToken;
                    try {
                      await runPayGoeasyFlow(myToken, true);
                    } finally {
                      if (myToken === window.__tgRunToken) {
                        window.__tgBusy = false;
                      }
                    }
                    return;
                  }

                  // 3. OTP request takes next priority
                  if (phase === 'NEED_OTP') {
                    window.__tgBusy = true;
                    const myToken = ++window.__tgRunToken;
                    try {
                      await runPayGoOtpFlow(myToken);
                    } finally {
                      if (myToken === window.__tgRunToken) {
                        window.__tgBusy = false;
                      }
                    }
                    return;
                  }

                  // 4. Running Taskl1 chain (explicitly started, reset after human check, or auto-looping on Taskl1_bot)
                  if ((phase === 'RUNNING_TASKL1' && cid !== window.__tgLastCycleId) || (phase === 'IDLE' && hash.includes('taskl1_bot') && lastHashHandled !== hash)) {
                    window.__tgLastCycleId = cid;
                    lastHashHandled = hash;
                    lastPhaseHandled = phase;
                    window.__tgBusy = true;
                    const myToken = ++window.__tgRunToken;
                    try {
                      await runTaskL1Flow(myToken);
                    } finally {
                      if (myToken === window.__tgRunToken) {
                        window.__tgBusy = false;
                      }
                    }
                    return;
                  }

                  // 5. Running PayGo email capture if user/state is already in RUNNING_PAYGO
                  if (phase === 'RUNNING_PAYGO' && st.igUser && !st.igEmail && lastPhaseHandled !== phase) {
                    lastPhaseHandled = phase;
                    window.__tgBusy = true;
                    const myToken = ++window.__tgRunToken;
                    try {
                      await runPayGoeasyFlow(myToken, false);
                    } finally {
                      if (myToken === window.__tgRunToken) {
                        window.__tgBusy = false;
                      }
                    }
                  }
                };

                window.addEventListener('hashchange', () => {
                  setTimeout(() => { window.__tgCheckAndDispatch(); }, 600);
                });

                setInterval(() => {
                  window.__tgCheckAndDispatch();
                }, 1200);

                setTimeout(() => {
                  window.__tgCheckAndDispatch();
                }, 1500);
              } catch (_) {}
            })();
        """.trimIndent()
    }
}
