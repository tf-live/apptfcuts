# Avisos de terceiros

O **TF vMix Cut** usa os componentes abaixo. O aviso de licença de cada um segue as regras da própria licença.

## libvmx (decodificador de vídeo do OMT)

Usado na versão com OMT. O código-fonte NÃO fica neste repositório: é baixado do GitHub durante o build
(`tools/build_native.sh`, versão fixa `31724bb96530325a989bc157c8e07538d6f1c4db`) e compilado para Android junto com
a pequena ponte `app/src/omtOn/cpp/vmx_jni.cpp`, que é nossa.

Projeto: https://github.com/openmediatransport/libvmx

```
MIT License

Copyright (c) 2025 Open Media Transport Contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## libomtnet / protocolo OMT (Open Media Transport)

O receptor OMT deste app (`core/OmtProtocol.kt`, `core/OmtClient.kt`) foi escrito do zero a partir da documentação do
protocolo (PROTOCOL.md) e do código de referência **libomtnet** (licença MIT, https://github.com/openmediatransport/libomtnet),
sem copiar código dele. Crédito ao projeto Open Media Transport (https://openmediatransport.org).

## srtdroid e o exemplo srtplayer (vídeo SRT)

- **srtdroid**, de Thibault B.: https://github.com/ThibaultBee/srtdroid
- `SrtDataSource` é baseado no app de exemplo **srtplayer** do mesmo autor (Apache License 2.0).

## Androidx Media3 / ExoPlayer, Jetpack Compose e demais bibliotecas AndroidX

© Google, licença Apache 2.0.

## vMix

vMix é marca da StudioCoast Pty Ltd. Este app não é afiliado a eles.
