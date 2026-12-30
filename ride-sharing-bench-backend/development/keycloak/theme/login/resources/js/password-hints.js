// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2
//
// Tells the user the password rules *before* they type (Keycloak only reports violations
// after submitting / leaving the field): registration ("password"), password change and
// reset ("password-new"). Live: the length rule turns green once met.
// __MIN_LENGTH__ is filled in by configure_keycloak.py from the realm's password policy.
(function () {
  'use strict'
  var MIN_LENGTH = __MIN_LENGTH__
  var TEXTS = {
    de: {
      length: function (n) { return 'Mindestens ' + n + ' Zeichen' },
      missing: function (n) { return 'noch ' + n },
      common: 'Keine häufig verwendeten Passwörter (z. B. „passwort123“) und nicht die eigene E-Mail-Adresse.',
      tip: 'Tipp: mehrere Wörter, z. B. „Bank am Brunnen Richtung Zeil“.',
    },
    en: {
      length: function (n) { return 'At least ' + n + ' characters' },
      missing: function (n) { return n + ' to go' },
      common: 'No commonly used passwords (e.g. “password123”) and not your own email address.',
      tip: 'Tip: use several words, e.g. “bench by the fountain towards town”.',
    },
  }

  function texts() {
    var lang = (document.documentElement.lang || 'en').slice(0, 2).toLowerCase()
    return TEXTS[lang] || TEXTS.en
  }

  function attach(input) {
    var t = texts()
    var hint = document.createElement('div')
    hint.id = 'pb-password-hint'
    hint.className = 'pb-password-hint'
    hint.setAttribute('aria-live', 'polite')

    var length = document.createElement('div')
    length.className = 'pb-password-hint__rule'
    var common = document.createElement('div')
    common.className = 'pb-password-hint__rule pb-password-hint__rule--info'
    common.textContent = t.common
    var tip = document.createElement('div')
    tip.className = 'pb-password-hint__tip'
    tip.textContent = t.tip
    hint.append(length, common, tip)

    function update() {
      var count = Array.from(input.value).length // characters, not UTF-16 units
      var ok = count >= MIN_LENGTH
      length.classList.toggle('pb-password-hint__rule--ok', ok)
      length.textContent = t.length(MIN_LENGTH) + (ok || count === 0 ? '' : ' (' + t.missing(MIN_LENGTH - count) + ')')
    }
    update()
    input.addEventListener('input', update)

    // Below the field (and its show-password button), above Keycloak's own error messages.
    var group = input.closest('.pf-v5-c-form__group') || input.parentElement
    var control = input.closest('.pf-v5-c-form__group-control') || group
    control.appendChild(hint)
    var described = input.getAttribute('aria-describedby')
    input.setAttribute('aria-describedby', (described ? described + ' ' : '') + hint.id)
  }

  function init() {
    var input = document.getElementById('password-new') || (document.getElementById('kc-register-form') && document.getElementById('password'))
    if (input) attach(input)
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init)
  else init()
})()
