Feature: Estado del periodo y pendientes por el gateway

  # Hasta la ola 7 este archivo probaba /v1/dashboard/summary, by-category, trend
  # y split-summary. Esas rutas se retiraron en la ola 7 (las cifras salen de una
  # sola fuente: /v1/estado/periodo). Del panel viejo solo queda /pending.

  Background:
    * url baseUrl
    * def hoy = java.time.LocalDate.now() + ''

  Scenario: El estado del periodo responde con sus totales
    Given path '/v1/estado/periodo'
    And request { budgetStartDay: 1, referenceDate: '#(hoy)' }
    When method POST
    Then status 200
    And match response.correct == true
    And match response.object.periodStart == '#notnull'
    And match response.object.periodEnd == '#notnull'
    And match response.object.totals.spent == '#number'
    And match response.object.totals.freeToSpend == '#number'

  Scenario: El estado del periodo respeta la fecha de referencia
    Given path '/v1/estado/periodo'
    And request { budgetStartDay: 1, referenceDate: '2026-03-15' }
    When method POST
    Then status 200
    And match response.correct == true
    And match response.object.periodStart == '2026-03-01'
    And match response.object.periodEnd == '2026-03-31'

  Scenario: Corte 31 en febrero (meses cortos)
    Given path '/v1/estado/periodo'
    And request { budgetStartDay: 31, referenceDate: '2026-02-10' }
    When method POST
    Then status 200
    And match response.correct == true
    # Febrero no tiene 31: el periodo empieza el 31 de enero, no revienta ni se
    # corre al 1 de febrero.
    And match response.object.periodStart == '2026-01-31'

  Scenario: El historial responde los periodos pedidos
    Given path '/v1/estado/historial'
    And request { budgetStartDay: 1, referenceDate: '#(hoy)', periods: 3 }
    When method POST
    Then status 200
    And match response.correct == true
    And match response.object.periods == '#[3]'

  Scenario: Get dashboard pending
    Given path '/v1/dashboard/pending'
    And request { userId: '#(userId)', budgetStartDay: 1 }
    When method POST
    Then status 200
    And match response.correct == true
    And match response.object == '#[]'

  Scenario: Get dashboard pending with referenceDate
    Given path '/v1/dashboard/pending'
    And request { userId: '#(userId)', budgetStartDay: 1, referenceDate: '2026-03-15' }
    When method POST
    Then status 200
    And match response.correct == true
    And match response.object == '#[]'

  Scenario: El userId del cuerpo se ignora y manda el token
    # Mandar el id de otra persona no sirve para ver sus cifras: la respuesta
    # sigue siendo la MIA (mi gasto de 777 esta ahi).
    * def nombreCat = 'Panel_' + java.lang.System.currentTimeMillis()
    Given path '/v1/categories/save'
    And request { userId: '#(userId)', name: '#(nombreCat)', type: 'EXPENSE' }
    When method POST
    Then status 200
    * def categoriaId = response.object.id

    Given path '/v1/movements/save'
    And request { userId: '#(userId)', categoryId: '#(categoriaId)', date: '#(hoy)', amount: 777, description: 'Gasto propio' }
    When method POST
    Then status 200
    And match response.correct == true

    # Mis cifras, pedidas sin userId...
    Given path '/v1/estado/periodo'
    And request { budgetStartDay: 1, referenceDate: '#(hoy)' }
    When method POST
    Then status 200
    * def mias = response.object.totals

    # ...son las mismas que salen si en el cuerpo va el id de otra persona.
    Given path '/v1/estado/periodo'
    And request { userId: 999999999, budgetStartDay: 1, referenceDate: '#(hoy)' }
    When method POST
    Then status 200
    And match response.correct == true
    And match response.object.totals == mias
