package com.earfun.switcher;
interface IBluetoothControl {
 String status(String address) = 0;
 String setMode(String address, int mode) = 1;
 void destroy() = 16777114;
}