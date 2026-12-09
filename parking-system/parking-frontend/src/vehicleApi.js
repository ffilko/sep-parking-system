export async function createVehicle(token, registrationPlate) {
  return fetch('/api/vehicles', {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
      Accept: 'application/json',
    },
    body: JSON.stringify({ registrationPlate }),
  })
}

export function vehicleError(status) {
  if (status === 400) return 'Unesite registarsku oznaku od 1 do 20 znakova.'
  if (status === 409) return 'Vozilo sa ovom registarskom oznakom već postoji na vašem nalogu.'
  return 'Vozilo trenutno nije moguće dodati. Pokušajte ponovo.'
}
