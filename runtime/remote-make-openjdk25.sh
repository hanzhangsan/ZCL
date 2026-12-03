#!/bin/bash
cd /home/ubuntu/zcl-openjdk/openjdk-mobile || exit 2
exec make -j1 static-libs-image > /home/ubuntu/zcl-openjdk-build2.log 2>&1
