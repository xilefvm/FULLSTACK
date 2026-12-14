import {expect, test} from '@playwright/test';

test.describe('editor visual de reglas', () => {
  test('crea una regla ORDER desde el editor visual y la guarda en el esquema', async ({page, request}) => {
    // Schema versions are immutable, so each run uses a new name.
    const name = `visual_${Date.now()}`;
    await page.goto('/');
    const schemas = page.locator('#esquemas');
    await schemas.getByLabel('Nombre', {exact: true}).fill(name);
    await schemas.getByLabel('Versión', {exact: true}).fill('1');
    await schemas.locator('textarea').fill(JSON.stringify({columns: [
      {name: 'start', type: 'DATE', required: true},
      {name: 'end', type: 'DATE'},
    ]}));

    await schemas.getByRole('button', {name: 'Editar columnas visualmente'}).click();
    await schemas.getByRole('button', {name: 'Añadir regla'}).click();
    const rules = schemas.getByRole('group', {name: 'Reglas entre columnas'});
    await rules.getByLabel(/^Antes/).selectOption('start');
    await rules.getByLabel(/^Después/).selectOption('end');
    await schemas.getByRole('button', {name: 'Usar estas columnas'}).click();
    await schemas.getByRole('button', {name: 'Guardar versión'}).click();

    await expect(page.getByText('Versión disponible para validar archivos.')).toBeVisible();
    const saved = await request.get(`/api/schemas/${name}/versions/1`);
    expect(saved.status()).toBe(200);
    expect(await saved.json()).toMatchObject({rules: [{type: 'ORDER', before: 'start', after: 'end'}]});
  });
});

test.describe('panel con rol de visor', () => {
  test('un visor ve el panel en solo lectura', async ({browser, baseURL}) => {
    const password = process.env['E2E_VIEWER_PASSWORD'];
    test.skip(!password, 'Set E2E_VIEWER_PASSWORD (and optionally E2E_VIEWER_USER) to run the viewer tests.');
    const context = await browser.newContext({
      baseURL,
      httpCredentials: {username: process.env['E2E_VIEWER_USER'] ?? 'consulta', password: password!},
    });
    const page = await context.newPage();
    await page.goto('/');

    await expect(page.getByText('acceso de solo lectura')).toBeVisible();
    await expect(page.getByRole('button', {name: 'Iniciar validación'})).toBeDisabled();
    await expect(page.getByRole('button', {name: 'Ejecutar ejemplo'})).toBeDisabled();
    await expect(page.getByRole('button', {name: 'Guardar versión'})).toBeDisabled();
    await context.close();
  });
});
