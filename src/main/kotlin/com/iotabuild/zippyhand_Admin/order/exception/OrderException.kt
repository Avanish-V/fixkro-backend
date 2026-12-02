package com.iotabuild.zippyhand_Admin.order.exception

class OrderNotFoundException(orderId: Long) :
    RuntimeException("Order not found with id=$orderId")

class OrderInvalidStateException(message: String) :
    IllegalStateException(message)
