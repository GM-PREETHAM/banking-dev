# Put the demo online

This publishes the public demo, with one-click visitor accounts, sample data and a daily reset. Your local copy and its data are not used or changed.

It needs two services: [Neon](https://neon.com) for the database and [Render](https://render.com) for the app. Both have free plans. Check their current limits and prices before you sign up, because they change.

## Before you start

- Push the latest code to GitHub and check that its tests passed.
- Create an owner code. Keep it private, for example in a password manager.

```powershell
$b = New-Object byte[] 24; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [BitConverter]::ToString($b).Replace('-','')
```

## 1. Create the database

1. In Neon, create a project. Choose Postgres 17 and the Singapore region.
2. Choose Connect, turn connection pooling off, and copy the connection string. It starts with postgresql:// and contains a password, so keep it private.

Use a new, empty database. The app refuses to use one that holds other data.

## 2. Create the app

1. In Render, choose New, then Blueprint, and connect this GitHub repository. Render reads render.yaml.
2. Enter DATABASE_URL (the Neon connection string) and OWNER_CODE (your owner code). Render creates AROHA_KEY itself.
3. Choose Apply and wait for the first deploy. It can take several minutes.
4. Open the onrender.com address that Render shows.

## 3. Check it

1. Try the customer, staff and admin buttons.
2. From a computer with this project, run the online checks with your address. They use the demo like a visitor, so the sample data changes until the next reset.

```powershell
Set-Location frontend; $env:AROHA_URL='https://your-address.onrender.com'; node verify-online.mjs; Remove-Item Env:AROHA_URL; Set-Location ..
```

3. Create your own sign-in. Choose Owner sign-in, then Create the owner account, and open Enter your owner code. It works once and gives you an administrator account that the daily reset keeps.

## Good to know

- On Render's free plan the app sleeps when nobody visits. The next visitor then waits a minute or two.
- Data resets at 4 am India time, or when the app next wakes.
- Every push to GitHub deploys again after the tests pass.
- Changing AROHA_KEY stops your owner account from signing in.
- CLIENT_IP_HEADER tells the app where the host puts each visitor's address. The value in render.yaml is only safe when every visitor comes through Cloudflare. On another host, leave it empty or use that host's own header.
- To take the demo offline, suspend or delete the service in Render.

Any other host that runs a Dockerfile works too. Give it the same four settings.
