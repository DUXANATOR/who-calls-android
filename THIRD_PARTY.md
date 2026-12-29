# Third-party software

The application code is released under the GNU GPL version 3. See [LICENSE](LICENSE).
The Android app contains the native RHVoice synthesizer with the Russian language and two voice datasets. It does not contain RHVoice's Android app, network package manager, MAGE or a system TTS dependency.

| Component | Source used |
|---|---|
| RHVoice 1.18.5 | [Olga Yakovleva and contributors](https://github.com/RHVoice/RHVoice/tree/6929324d2f0486dc889aebe4e0a630d9ea30b143) |
| Russian language | [RHVoice/Russian](https://github.com/RHVoice/Russian/tree/3483d43d9365a668789712f0842ae726d9a2c0c5) |
| Елена, 24 kHz | [RHVoice/elena-rus](https://github.com/RHVoice/elena-rus/tree/111ea945b03a995b4029c760c996bd35535dfca0) |
| Александр, 24 kHz | [RHVoice/aleksandr-rus](https://github.com/RHVoice/aleksandr-rus/tree/33c35a2a96dfd000b8ce69a4cc8adc125627e0bd) |

See the [RHVoice licensing notes](https://github.com/RHVoice/RHVoice/blob/1.18.5/doc/en/License.md) and each upstream repository. The models are the versions referenced in the RHVoice 1.18.5 tree. The 16 kHz alternatives are omitted from the APK. The application uses the stock 24 kHz voice files, without retraining.

The local modification to RHVoice replaces the Boost string case conversion and dash substitution in `src/core/voice.cpp` with C++ standard library code. The exact transformation is in [scripts/voice.py](scripts/voice.py). This project supplies its own JNI adapter and CMake configuration. The APK includes notices for the HTS Engine (HTS Working Group), UTF8-CPP (Nemanja Trifunovic) and RapidXML (Marcin Kalicinski) in `assets/LICENSE.txt`. Their complete source is included in the RHVoice source archive in each release.

The Gradle wrapper is from the Gradle project, licensed under [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). Build tools and Android SDK components remain subject to their own terms.

Download **WhoCalls-source.zip** from [Releases](https://github.com/DUXANATOR/who-calls-android/releases) for the application sources and exact upstream inputs in one archive. The GitHub-generated source archives instead download those inputs at build time.
