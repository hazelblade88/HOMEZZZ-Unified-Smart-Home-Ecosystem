HOMEZZZ – Unified Smart Home Ecosystem

<p align="center">
  <img src="HOMEZZZ/assets/homezzz-logo.png" width="300" alt="HOMEZZZ Logo">
</p>

<h1 align="center">HOMEZZZ – Unified Smart Home Ecosystem</h1>

<p align="center">
  One App. Multiple Devices. One Connected Home.
</p>


One App. Multiple Devices. One Connected Home.

HOMEZZZ is an all-in-one smart home ecosystem designed to bring devices from different brands under a single control platform.

Today, smart home devices often require separate applications for controlling lights, appliances, televisions, and other connected devices. HOMEZZZ aims to solve this fragmentation by bringing home automation, television control, and local AI assistance together in one Android application.

The project combines embedded systems, Android development, local AI, and network communication to create a unified smart home experience.

✨ Key Features

🏠 Smart Home Automation
- ESP8266-based 6-channel relay controller.
- Individual appliance control.
- Master ON/OFF control.
- Custom appliance names.
- Countdown timers.
- Weekly schedules.
- Automation runs directly on the ESP8266 without requiring the AI server to remain online.

📺 LG Smart TV Control
- Local Wi-Fi communication with compatible LG webOS TVs.
- Navigation, OK, Back and Home controls.
- Volume and mute control.
- Launch supported TV applications.
- Input selection and media controls.
- Wake-on-LAN support for compatible TV configurations.

🤖 Local AI Assistant
- Powered by Ollama and a locally hosted language model.
- Natural-language interaction through the Android application.
- Understands home automation requests.
- Can create, manage and delete appliance schedules.
- General AI chat through the local PC server.
- No cloud AI API required.

📱 All-in-One Android Application
- Smart appliance control.
- Automation and scheduling.
- LG TV remote.
- AI chat interface.
- Centralized network configuration.

🛠️ Technology Stack

| Component | Technology |
|---|---|
| Android application | Kotlin, Jetpack Compose |
| Home automation | ESP8266 |
| Firmware development | Arduino IDE, C++ |
| AI backend | Python |
| AI inference | Ollama |
| Language model | Qwen 3 4B |
| TV integration | LG webOS local control |
| Communication | HTTP, Wi-Fi, TCP/IP |

🏗️ System Architecture


             ANDROID APPLICATION
                     |
        +------------+------------+
        |            |            |
     HOME         LG TV        AI CHAT
  AUTOMATION     CONTROL          |
        |            |            |
        v            v            v
     ESP8266       LG TV       PYTHON SERVER
   CONTROLLER   (webOS)             |
        |                         Ollama
        |                       Local LLM
        v
   RELAY MODULES
        |
   HOME APPLIANCES

       All connected through
          LOCAL Wi-Fi


🔌 How It Works

Home Automation: The Android application communicates directly with the ESP8266 over the local Wi-Fi network. Timers and weekly schedules are stored on the controller and can operate independently of the PC.

TV Control: The application communicates directly with a compatible LG webOS television over the local network.

AI Assistant:The Android application communicates with a Python server running on a PC. The server uses Ollama to process natural-language requests and interact with supported home automation and TV functions.

🎯 Project Vision

The long-term vision of HOMEZZZ is to create a unified smart home platform that can communicate with devices from different manufacturers without requiring users to switch between multiple applications.

I want to expand the system to support more smart device brands, protocols, and automation platforms while keeping AI processing local and giving users greater control over their data.

🚀 Current Development Status

HOMEZZZ is an evolving prototype.

The project brings together:
- ESP8266-based home automation.
- Android-based unified control.
- LG webOS TV integration.
- Local AI using Ollama.

Hardware compatibility, Android builds, and integrations should be validated on the target devices before deployment.

🔐 Privacy and Connectivity

- AI inference runs locally through Ollama.
- Device communication is designed for the local network.
- No cloud AI API is required.
- The system does not require a cloud database.

Keep the AI server and connected devices on a trusted network. Do not expose the development server directly to the public internet.

👨‍💻 Developer

Developed as a personal engineering project exploring:

- Internet of Things (IoT)
- Embedded Systems
- Android Development
- Local Artificial Intelligence
- Smart Home Automation
- Network Communication

HOMEZZZ – Bringing different smart devices together under one application.

---

This project is under active development. Contributions, suggestions, and feedback are welcome.
