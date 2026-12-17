# MaaS (Mobile as a Server)
Maas is a application where you can convert your android phone into cloud server. You can host your Websites , Python apps, Nodejs or services using your mobile phone.

### Live Proof

Vist **<https://maas.wiperspace.com>** - This website is live and hosted from my own mobile ( If site is not opening then think i am not in home or there is no electricity in my home )

>**Note:** To use your phone as a cloud server ,  you will need a **custom domain** and a **Cloudflare account**".

## Download and install
Want to use the app?

* Go to **Releases** tab on Github and download the latest apk.
* Install it on your android phone (Android 9 or newer) ( ios users please dont be sad , i am trying to make it on ios too )

## How to use (step by step guide)
### 1. Check Setup( Home & Setting )

* Open the app to see your phone Spec on **Home**.
* Go to **Settings** and check that:
* **Termux Linux** is Active.
* **Ubuntu 24 Container** is Active.
* **Also** check cloudflare tunnel section and see if cloudflare binary is installed or not , if not install it

### 2. Deploy a Website (Services)
* Goto **Services and Click Deploy New Service**.
* Pick a template: **Any services like python or php**.
* Enter a project name and port , upload your files, and tap **Deploy**.
* On any service Card, you can **Start / Stop / Restart**, browse **Files**, **Edit**, or **Delete**".

### 3. Put Your Site Online (Public Access)
 * **Option A - Custom Domain ( Personally Recommended):**
   1. Go **Settings and click Cloudflare Tunnel**, pick **Custom Domain**, paste your **Cloudflare API Token**, verify, and save.
   2. In **Services**, make sure your app is Running, then tap **Custom Domain** and configure it.
   3. Pick your domain and subdomain , then tap **Deploy domain**. Once live, tap **Open in Browser**!
 * **Option B - Quick Tunnel (Not recommended):**
   1. Make sure your app is **Running** and tap **Quick Tunnel**.
   2. The badge will turn green if you were lucky (**Quick Tunnel Active**). *(Just wait for DNS. if it doesnot work then try using custom domain)*

### 4. Host from the Linux Terminal (Ubuntu and python example)

1. Go to **Terminal** and install Python and Nano:
2. Create folder to your HTML page:
3. Start the python server in background on port xxxx:
4. Go to Services and click Deploy new **Services**, choose **Any template**, set project Name **Demo** and port to **9080** and then Deploy to **Local**
5. On the project **Demo**, tap Custom Domain**, choose your domain and tap **Deploy**.
6. To stop the server later (Just use pkill and kill it)

### 5.Databases & Desktop Console

* **Databases:** Go to **Services and then click Databases** to view SQLite / MariaDB tables and run queries.
* **Desktop Console:** Open the local IP shown in **Desktop Web Console** and open it in browser :)


## How This Was Made
This project was built with:

* **Kotlin & Jetpack Compose** for the Android app and UI.
* **Termux PRoot and Ubuntu** with C /JNI bindings to run real Linux shell without root.
* **SQLite, Redis, PHP** for hosting apps and databases.
* **Cloudflared Tunnel** to put local phone ports to Https.

## Here's how to build from source :)
*(If you want to use the app, download the APK from **Releases** Else)*
1. Clone the Repo:
    **git clone https://github.com/rajacharya987/MaaS**
2. Open the project in **Android Studio (use Sdk 36 and NDK 28.2.any, and JDK 17/21).**
3. Build and install the debug APK: **./gradlew assembleDebug** And **./gradlew installDebug**


## AI DISCLOSURE
Yes I have **Used ai** for UI styling and code debugging. and to fix some gradle build error :( 