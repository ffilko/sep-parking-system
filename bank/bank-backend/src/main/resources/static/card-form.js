// Convenience only: the bank checks the same rules again on the server (CardForm.java).
const form = document.querySelector('.card-form')
const button = form.querySelector('button')
const brands = /^(4(\d{12}|\d{15}|\d{18})|(5[1-5]\d\d|222[1-9]|22[3-9]\d|2[3-6]\d\d|27[01]\d|2720)\d{12})$/

function passesLuhn(digits) {
  let sum = 0
  for (let fromRight = 0; fromRight < digits.length; fromRight++) {
    let digit = Number(digits[digits.length - 1 - fromRight])
    if (fromRight % 2 === 1) digit = digit > 4 ? digit * 2 - 9 : digit * 2
    sum += digit
  }
  return sum % 10 === 0
}

// Field name to a function that returns the message, or an empty text when the value is fine.
const rules = {
  pan(value) {
    const digits = value.replaceAll(' ', '')
    if (!/^\d{13,19}$/.test(digits) || !passesLuhn(digits)) return 'Broj kartice nije ispravan.'
    return brands.test(digits) ? '' : 'Prihvatamo samo Visa i Mastercard kartice.'
  },
  expiry(value) {
    const parts = /^(0[1-9]|1[0-2])\/(\d\d)$/.exec(value)
    if (!parts) return 'Unesi datum u formatu MM/YY.'
    const today = new Date()
    const lastValidMonth = (2000 + Number(parts[2])) * 12 + Number(parts[1]) - 1
    return lastValidMonth < today.getFullYear() * 12 + today.getMonth() ? 'Kartica je istekla.' : ''
  },
  securityCode: (value) => (/^\d{3}$/.test(value) ? '' : 'Sigurnosni kod ima tačno 3 cifre.'),
  holderName: (value) => (/^\p{L}[\p{L} .'-]{1,25}$/u.test(value) ? '' : 'Unesi ime i prezime kao na kartici (2 do 26 znakova).'),
}

for (const [name, rule] of Object.entries(rules)) {
  const input = form.elements[name]
  const output = document.getElementById(`${name}-error`)
  const check = () => input.setCustomValidity(rule(input.value.trim()))
  const show = () => {
    output.textContent = input.validationMessage
    input.setAttribute('aria-invalid', String(!input.validity.valid))
  }
  check()
  input.addEventListener('input', () => {
    check()
    output.textContent = ''
    input.removeAttribute('aria-invalid')
  })
  input.addEventListener('blur', () => { if (input.value) show() })
  input.addEventListener('invalid', show)
}

// A second click must not send the form again; the bank also refuses to charge twice.
form.addEventListener('submit', () => { button.disabled = true })
window.addEventListener('pageshow', () => { button.disabled = false })
