package com.exemplo.mapeador;

import com.exemplo.mapeador.IKeyListener;

interface IInjector {
    void destroy() = 16777114; // código reservado pelo Shizuku
    boolean tap(float x, float y) = 1;
    void setListener(IKeyListener listener) = 2;
    void play(String mapping) = 3;
    void stop() = 4;
}
