# personal-goal-tracker
Started creting after subscribing to claud paid plan for the first time and inspired by it's power. Started purely on vibe coading. This is a google drive based free database hosting based web and mobile app bundle. Mobile app is just a wrapper over the webpage type. It use google OAuth, client id etc. they are connected to midhunvijayvs@gmail.com

## How to update (deployment)

There is no build step for the website. GitHub Pages serves the `RemoteMain` branch.

```
cd "D:\soulcast projects\personal-goal-tracker"
git add -A
git commit -m "What changed"
git push origin RemoteMain
```

- The website (and the installed app) updates about a minute after the push. Reopen the app twice to get it.
- After changing `index.html`, bump `CACHE_NAME` in `sw.js` so installed copies pick up the new version.
- Changes inside `android/` also make GitHub Actions build a new Android APK. Download it on the phone from
  https://github.com/midhunvijayvs/personal-goal-tracker/releases/latest/download/PersonalAssistant.apk
  See `android/README.md` for details and the one-time setup.
